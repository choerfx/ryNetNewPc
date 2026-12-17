use std::cell::RefCell;
use std::rc::Rc;

use rynet_plugin_sdk::{self as sdk, Value, crypto};

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Mode {
    Udp,
    Lwo,
    Tcp,
    Shadowsocks,
}

impl Mode {
    pub fn name(self) -> &'static str {
        match self {
            Mode::Udp => "udp",
            Mode::Lwo => "lwo",
            Mode::Tcp => "tcp",
            Mode::Shadowsocks => "shadowsocks",
        }
    }

    fn parse(s: &str) -> Option<Self> {
        Some(match s {
            "udp" | "" => Mode::Udp,
            "lwo" => Mode::Lwo,
            "tcp" | "udp2tcp" | "udp-over-tcp" => Mode::Tcp,
            "shadowsocks" | "ss" => Mode::Shadowsocks,
            _ => return None,
        })
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Route {
    pub mode: Mode,
    pub host: String,
    pub port: u16,
}

impl Route {
    pub fn label(&self) -> String {
        format!("{} {}:{}", self.mode.name(), self.host, self.port)
    }
}

pub fn routes(v: Option<&Value>, host: &str, port: u16) -> Result<Vec<Route>, String> {
    let mut out = Vec::new();
    for r in v.and_then(Value::as_array).into_iter().flatten() {
        let mode = r["mode"].as_str().unwrap_or("udp");
        let mode = Mode::parse(mode).ok_or_else(|| format!("unknown obfuscation mode {mode}"))?;
        let h = r["server"].as_str().filter(|s| !s.is_empty()).unwrap_or(host).to_string();
        let p = r["port"].as_u64().and_then(|p| u16::try_from(p).ok()).filter(|p| *p > 0).unwrap_or(port);
        out.push(Route { mode, host: h, port: p });
    }
    if out.is_empty() {
        out.push(Route { mode: Mode::Udp, host: host.into(), port });
    }
    Ok(out)
}

const INIT: (u8, usize) = (1, 148);
const RESP: (u8, usize) = (2, 92);
const COOKIE: (u8, usize) = (3, 64);
const DATA: (u8, usize) = (4, 16);
const LWO_BIT: u8 = 0x80;

fn lwo_header(p: &mut [u8], key_byte: u8) -> Option<&mut [u8]> {
    let ty = *p.first()? ^ key_byte;
    let len = [INIT, RESP, COOKIE, DATA].iter().find(|(t, _)| *t == ty)?.1;
    p.get_mut(..len)
}

pub fn lwo_hide(p: &mut [u8], key: &[u8; 32], noise: u8) {
    let Some(h) = lwo_header(p, 0) else { return };
    h.iter_mut().enumerate().for_each(|(i, b)| *b ^= key[i % 32]);
    h[1] = noise | LWO_BIT;
}

pub fn lwo_show(p: &mut [u8], key: &[u8; 32]) {
    let Some(h) = lwo_header(p, key[0]) else { return };
    h.iter_mut().enumerate().for_each(|(i, b)| *b ^= key[i % 32]);
    h[1] = 0;
}

const SS_PASSWORD: &[u8] = b"mullvad";
const SS_TARGET: [u8; 7] = [1, 127, 0, 0, 1, 0xca, 0x6c];

pub fn ss_key(password: &[u8]) -> [u8; 32] {
    let a = crypto::hash(crypto::hash::MD5, password);
    let b = crypto::hash(crypto::hash::MD5, &[&a[..], password].concat());
    let mut k = [0u8; 32];
    k[..16].copy_from_slice(&a);
    k[16..].copy_from_slice(&b);
    k
}

fn ss_subkey(key: &[u8; 32], salt: &[u8]) -> Option<[u8; 32]> {
    let mut sub = [0u8; 32];
    crypto::hkdf(crypto::hash::SHA1, salt, key, b"ss-subkey", &mut sub).ok()?;
    Some(sub)
}

pub fn ss_seal(key: &[u8; 32], p: &[u8]) -> Option<Vec<u8>> {
    let salt = crypto::random_key();
    let sub = ss_subkey(key, &salt)?;
    let mut body = Vec::with_capacity(SS_TARGET.len() + p.len() + 16);
    body.extend_from_slice(&SS_TARGET);
    body.extend_from_slice(p);
    crypto::seal(crypto::aead::AES256_GCM, &sub, &[0u8; 12], b"", &mut body).ok()?;
    Some([&salt[..], &body].concat())
}

pub fn ss_open<'a>(key: &[u8; 32], p: &'a mut [u8]) -> Option<&'a mut [u8]> {
    if p.len() < 32 + 16 + 7 {
        return None;
    }
    let (salt, body) = p.split_at_mut(32);
    let sub = ss_subkey(key, salt)?;
    let n = crypto::open(crypto::aead::AES256_GCM, &sub, &[0u8; 12], b"", body).ok()?;
    let skip = match body.first()? {
        1 => 7,
        4 => 19,
        _ => return None,
    };
    body.get_mut(skip..n)
}

enum Link {
    Udp(sdk::Datagram),
    Lwo { sock: sdk::Datagram, tx: [u8; 32], rx: [u8; 32] },
    Tcp { stream: sdk::Stream, write: sdk::sync::Mutex, frames: RefCell<Vec<u8>> },
    Shadowsocks { sock: sdk::Datagram, key: [u8; 32] },
}

pub struct Pipe {
    pub route: Route,
    link: Link,
    scratch: RefCell<Vec<u8>>,
}

impl Pipe {
    pub async fn open(route: &Route, client: &[u8; 32], server: &[u8; 32]) -> sdk::Result<Self> {
        let link = match route.mode {
            Mode::Udp => Link::Udp(sdk::udp(&route.host, route.port).await?),
            Mode::Lwo => Link::Lwo { sock: sdk::udp(&route.host, route.port).await?, tx: *server, rx: *client },
            Mode::Tcp => Link::Tcp {
                stream: sdk::timeout(8000, sdk::tcp(&route.host, route.port)).await?,
                write: sdk::sync::Mutex::new(),
                frames: RefCell::new(Vec::new()),
            },
            Mode::Shadowsocks => Link::Shadowsocks { sock: sdk::udp(&route.host, route.port).await?, key: ss_key(SS_PASSWORD) },
        };
        Ok(Self { route: route.clone(), link, scratch: RefCell::new(Vec::new()) })
    }

    fn wrap(&self, p: &[u8]) -> Option<Vec<u8>> {
        match &self.link {
            Link::Udp(_) => None,
            Link::Lwo { tx, .. } => {
                let mut v = p.to_vec();
                lwo_hide(&mut v, tx, sdk::random_range(0, 255) as u8);
                Some(v)
            }
            Link::Tcp { .. } => {
                let len = u16::try_from(p.len()).ok()?;
                Some([&len.to_be_bytes()[..], p].concat())
            }
            Link::Shadowsocks { key, .. } => ss_seal(key, p),
        }
    }

    pub async fn send(&self, p: &[u8]) -> sdk::Result<()> {
        let wrapped = self.wrap(p);
        let data = wrapped.as_deref().unwrap_or(p);
        match &self.link {
            Link::Udp(s) | Link::Lwo { sock: s, .. } | Link::Shadowsocks { sock: s, .. } => s.send(data).await,
            Link::Tcp { stream, write, .. } => {
                let _g = write.lock().await;
                stream.write_all(data).await
            }
        }
    }

    pub fn try_send(self: &Rc<Self>, p: &[u8]) {
        match &self.link {
            Link::Tcp { .. } => {
                let me = self.clone();
                let data = p.to_vec();
                sdk::spawn(async move {
                    let _ = me.send(&data).await;
                });
            }
            Link::Udp(s) | Link::Lwo { sock: s, .. } | Link::Shadowsocks { sock: s, .. } => {
                let wrapped = self.wrap(p);
                let _ = s.try_send(wrapped.as_deref().unwrap_or(p));
            }
        }
    }

    pub async fn recv(&self, buf: &mut [u8]) -> sdk::Result<usize> {
        match &self.link {
            Link::Udp(s) => s.recv(buf).await,
            Link::Lwo { sock, rx, .. } => {
                let n = sock.recv(buf).await?;
                lwo_show(&mut buf[..n], rx);
                Ok(n)
            }
            Link::Tcp { stream, frames, .. } => loop {
                {
                    let mut f = frames.borrow_mut();
                    if f.len() >= 2 {
                        let n = usize::from(u16::from_be_bytes([f[0], f[1]]));
                        if f.len() >= 2 + n {
                            let m = n.min(buf.len());
                            buf[..m].copy_from_slice(&f[2..2 + m]);
                            f.drain(..2 + n);
                            return Ok(m);
                        }
                    }
                }
                let mut chunk = [0u8; 16384];
                let n = stream.read(&mut chunk).await?;
                if n == 0 {
                    return Err(sdk::Error::new("udp-over-tcp: the server closed the connection"));
                }
                frames.borrow_mut().extend_from_slice(&chunk[..n]);
            },
            Link::Shadowsocks { sock, key } => loop {
                let mut tmp = std::mem::take(&mut *self.scratch.borrow_mut());
                tmp.resize(buf.len() + 64, 0);
                let n = sock.recv(&mut tmp).await?;
                let got = ss_open(key, &mut tmp[..n]).map(|b| {
                    let m = b.len().min(buf.len());
                    buf[..m].copy_from_slice(&b[..m]);
                    m
                });
                *self.scratch.borrow_mut() = tmp;
                if let Some(m) = got {
                    return Ok(m);
                }
            },
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn lwo_round_trip_keeps_the_header() {
        let key = [0x5a; 32];
        let mut p = vec![0u8; 148 + 10];
        p[0] = 1;
        p[4..8].copy_from_slice(&[9, 8, 7, 6]);
        let orig = p.clone();
        lwo_hide(&mut p, &key, 0x13);
        assert_ne!(p[..148], orig[..148]);
        assert!(p[1] & LWO_BIT != 0);
        assert_eq!(p[148..], orig[148..]);
        lwo_show(&mut p, &key);
        assert_eq!(p, orig);
    }

    #[test]
    fn routes_default_to_plain_udp() {
        let r = routes(None, "1.2.3.4", 51820).unwrap();
        assert_eq!(r, vec![Route { mode: Mode::Udp, host: "1.2.3.4".into(), port: 51820 }]);
        let v = rynet_plugin_sdk::json!([{ "mode": "lwo" }, { "mode": "shadowsocks", "server": "5.6.7.8", "port": 443 }, { "mode": "tcp", "port": 80 }]);
        let r = routes(Some(&v), "1.2.3.4", 51820).unwrap();
        assert_eq!(r.iter().map(Route::label).collect::<Vec<_>>(), ["lwo 1.2.3.4:51820", "shadowsocks 5.6.7.8:443", "tcp 1.2.3.4:80"]);
        assert!(routes(Some(&rynet_plugin_sdk::json!([{ "mode": "x" }])), "h", 1).is_err());
    }
}
