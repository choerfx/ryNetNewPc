use std::cell::{Cell, RefCell};
use std::collections::{HashMap, HashSet, VecDeque};
use std::future::Future;
use std::pin::Pin;
use std::rc::Rc;
use std::sync::Arc;
use std::task::{Context, Poll, Wake, Waker};

use crate::abi::{conn, ev};

type Task = Pin<Box<dyn Future<Output = ()>>>;

#[derive(Default)]
struct Exec {
    tasks: Vec<Option<Task>>,
    wakers: Vec<Option<Waker>>,
    free: Vec<usize>,
    waiters: HashMap<u32, Vec<Waker>>,
    gens: HashMap<u32, u64>,
    fired: HashSet<u32>,
}

const BUDGET: u32 = 256;

thread_local! {
    static LEFT: Cell<u32> = const { Cell::new(BUDGET) };
    static EXEC: RefCell<Exec> = RefCell::new(Exec::default());
    static READY: RefCell<VecDeque<usize>> = const { RefCell::new(VecDeque::new()) };
    static QUEUED: RefCell<HashSet<usize>> = RefCell::new(HashSet::new());
    static APP: RefCell<Option<Rc<dyn Dispatch>>> = const { RefCell::new(None) };
}

struct TaskWaker(usize);

impl Wake for TaskWaker {
    fn wake(self: Arc<Self>) {
        self.wake_by_ref();
    }
    fn wake_by_ref(self: &Arc<Self>) {
        if QUEUED.with(|q| q.borrow_mut().insert(self.0)) {
            READY.with(|r| r.borrow_mut().push_back(self.0));
        }
    }
}

pub fn spawn(f: impl Future<Output = ()> + 'static) {
    let id = EXEC.with(|e| {
        let mut e = e.borrow_mut();
        let t: Task = Box::pin(f);
        let id = match e.free.pop() {
            Some(i) => {
                e.tasks[i] = Some(t);
                i
            }
            None => {
                e.tasks.push(Some(t));
                e.wakers.push(None);
                e.tasks.len() - 1
            }
        };
        e.wakers[id] = Some(Waker::from(Arc::new(TaskWaker(id))));
        id
    });
    QUEUED.with(|q| q.borrow_mut().insert(id));
    READY.with(|r| r.borrow_mut().push_back(id));
}

pub(crate) fn run() {
    loop {
        let Some(id) = READY.with(|r| r.borrow_mut().pop_front()) else { break };
        QUEUED.with(|q| q.borrow_mut().remove(&id));
        let (task, waker) = EXEC.with(|e| {
            let mut e = e.borrow_mut();
            let t = e.tasks.get_mut(id).and_then(Option::take);
            (t, e.wakers.get(id).cloned().flatten())
        });
        let (Some(mut t), Some(waker)) = (task, waker) else { continue };
        let mut cx = Context::from_waker(&waker);
        match t.as_mut().poll(&mut cx) {
            Poll::Ready(()) => EXEC.with(|e| {
                let mut e = e.borrow_mut();
                e.wakers[id] = None;
                e.free.push(id);
            }),
            Poll::Pending => EXEC.with(|e| e.borrow_mut().tasks[id] = Some(t)),
        }
    }
}

pub(crate) fn fire(h: u32) {
    let ws = EXEC.with(|e| {
        let mut e = e.borrow_mut();
        *e.gens.entry(h).or_default() += 1;
        e.fired.insert(h);
        e.waiters.remove(&h).unwrap_or_default()
    });
    for w in ws {
        w.wake();
    }
}

pub(crate) fn forget(h: u32) {
    EXEC.with(|e| {
        let mut e = e.borrow_mut();
        e.waiters.remove(&h);
        e.fired.remove(&h);
        e.gens.remove(&h);
    });
}

pub(crate) struct Wait<'a> {
    hs: &'a [u32],
    start: Option<Vec<u64>>,
}

pub(crate) fn wait(hs: &[u32]) -> Wait<'_> {
    Wait { hs, start: None }
}

impl Future for Wait<'_> {
    type Output = ();
    fn poll(mut self: Pin<&mut Self>, cx: &mut Context<'_>) -> Poll<()> {
        EXEC.with(|e| {
            let mut e = e.borrow_mut();
            let now: Vec<u64> = self.hs.iter().map(|h| e.gens.get(h).copied().unwrap_or(0)).collect();
            let hit = match &self.start {
                Some(start) => start.iter().zip(&now).any(|(a, b)| b > a),
                None => self.hs.iter().fold(false, |hit, h| e.fired.remove(h) | hit),
            };
            if hit {
                for h in self.hs {
                    e.fired.remove(h);
                }
                return Poll::Ready(());
            }
            if self.start.is_none() {
                self.start = Some(now);
            }
            for h in self.hs {
                let ws = e.waiters.entry(*h).or_default();
                if !ws.iter().any(|w| w.will_wake(cx.waker())) {
                    ws.push(cx.waker().clone());
                }
            }
            Poll::Pending
        })
    }
}

pub(crate) trait Dispatch {
    fn open(&self, h: u32, kind: u32);
    fn stop(&self);
}

struct App<P: crate::Plugin>(Rc<P>);

impl<P: crate::Plugin> Dispatch for App<P> {
    fn open(&self, h: u32, kind: u32) {
        let p = self.0.clone();
        match kind {
            conn::TCP => spawn(p.tcp(crate::Conn::from_raw(h))),
            conn::UDP => spawn(p.udp(crate::UdpSession::from_raw(h))),
            conn::STREAM_TRANSPORT => spawn(p.stream_transport(crate::Conn::from_raw(h))),
            conn::DATAGRAM_TRANSPORT => spawn(p.datagram_transport(crate::UdpSession::from_raw(h))),
            _ => {
                let _ = unsafe { crate::sys::close(h) };
            }
        }
    }
    fn stop(&self) {
        self.0.stop();
    }
}

#[doc(hidden)]
pub fn init<P: crate::Plugin>() -> i32 {
    let cfg = match crate::Config::load() {
        Ok(c) => c,
        Err(e) => return e.give(),
    };
    match P::init(cfg) {
        Ok(p) => {
            let p = Rc::new(p);
            APP.with(|a| *a.borrow_mut() = Some(Rc::new(App(p.clone()))));
            spawn(p.start());
            run();
            0
        }
        Err(e) => e.give(),
    }
}

pub async fn coop() {
    let left = LEFT.with(Cell::get);
    if left > 0 {
        LEFT.with(|l| l.set(left - 1));
        return;
    }
    crate::sleep(0).await;
}

#[doc(hidden)]
pub fn event(kind: u32, a: u32, b: u32) -> i32 {
    LEFT.with(|l| l.set(BUDGET));
    match kind {
        ev::OPEN => {
            if let Some(app) = APP.with(|x| x.borrow().clone()) {
                app.open(a, b);
            }
        }
        ev::STOP => {
            if let Some(app) = APP.with(|x| x.borrow().clone()) {
                app.stop();
            }
        }
        _ => fire(a),
    }
    run();
    0
}

#[doc(hidden)]
pub fn parse_link(f: fn(&str) -> crate::Result<serde_json::Value>) -> i32 {
    let link = crate::arg();
    match f(&String::from_utf8_lossy(&link)) {
        Ok(v) => {
            let s = v.to_string();
            unsafe { crate::sys::ret(s.as_ptr(), s.len()) }
        }
        Err(e) => e.give(),
    }
}

#[doc(hidden)]
pub fn servers<F: Future<Output = crate::Result<crate::ServerList>> + 'static>(f: fn(crate::Config) -> F) -> i32 {
    let cfg = match crate::Config::load() {
        Ok(c) => c,
        Err(e) => return e.give(),
    };
    spawn(async move {
        let v = match f(cfg).await {
            Ok(l) => serde_json::json!({ "links": l.links.join("\n"), "title": l.title, "expire": l.expire, "info": l.info }),
            Err(e) => serde_json::json!({ "error": e.to_string() }),
        };
        let s = v.to_string();
        let _ = unsafe { crate::sys::ret(s.as_ptr(), s.len()) };
    });
    run();
    0
}
