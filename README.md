<picture>
  <source media="(prefers-color-scheme: dark)" srcset=".github/assets/banner-dark.webp">
  <img src=".github/assets/banner-light.webp" alt="ryNet — защищённые подключения на своём ядре. Android, Windows и Linux" width="100%">
</picture>

<p align="center">
  <a href="https://rynet.app/download/"><picture><source media="(prefers-color-scheme: dark)" srcset=".github/assets/btn-download-dark.webp"><img src=".github/assets/btn-download-light.webp" alt="Скачать" height="48"></picture></a>
  <a href="https://rynet.app/docs/"><picture><source media="(prefers-color-scheme: dark)" srcset=".github/assets/btn-docs-dark.webp"><img src=".github/assets/btn-docs-light.webp" alt="Справка" height="48"></picture></a>
  <a href="https://t.me/rynetapp"><picture><source media="(prefers-color-scheme: dark)" srcset=".github/assets/btn-channel-dark.webp"><img src=".github/assets/btn-channel-light.webp" alt="Канал в Telegram" height="48"></picture></a>
  <a href="https://t.me/rynetforum"><picture><source media="(prefers-color-scheme: dark)" srcset=".github/assets/btn-forum-dark.webp"><img src=".github/assets/btn-forum-light.webp" alt="Форум в Telegram" height="48"></picture></a>
  <a href="https://rynet.app/"><picture><source media="(prefers-color-scheme: dark)" srcset=".github/assets/btn-site-dark.webp"><img src=".github/assets/btn-site-light.webp" alt="rynet.app" height="48"></picture></a>
</p>

<p align="center">Клиент для защищённых подключений со своим ядром на Rust:<br>Android, Android TV, Windows и Linux.</p>

<picture>
  <source media="(prefers-color-scheme: dark)" srcset=".github/assets/features-dark.webp">
  <img src=".github/assets/features-light.webp" alt="Свои правила, популярные протоколы, бережёт батарею, без утечек при сбое, цепочка из двух серверов, Android TV" width="100%">
</picture>

## Протоколы

VLESS (REALITY, TLS, XTLS Vision, XHTTP, gRPC, WebSocket, HTTPUpgrade, VLESS Encryption) ·
VMess AEAD · Trojan · Hysteria 2 · Shadowsocks (AEAD и 2022) · SOCKS · HTTP

ClientHello совпадает с uTLS: Chrome, Firefox, Safari, iOS, Edge.

Плагинами: TUIC, Mullvad, simple-obfs.
Как написать свой — [plugins.rynet.app](https://plugins.rynet.app).

Работает через TUN или как локальный SOCKS5/HTTP-прокси, для серверов есть `rynet-cli`.

## Сборка

| Папка | Что внутри |
|---|---|
| [`core`](core) | ядро на Rust |
| [`android`](android) | приложение для Android и Android TV (Kotlin, Jetpack Compose) |
| [`desktop-qt`](desktop-qt) | приложение для Linux и Windows (Qt Quick) |
| [`plugins`](plugins) | SDK плагинов и сами плагины (WebAssembly) |

Нужны Rust (stable; для Android ещё nightly с `rust-src`), JDK 21, Android SDK и NDK 29.0.14206865,
для ПК — Qt 6.8+ и CMake.

```bash
cd core && cargo test --workspace --locked
cd android && ./gradlew assembleRelease
cd core && cargo build --release -p rv-desktop
cd desktop-qt && cmake -S . -B build -G Ninja -DCMAKE_BUILD_TYPE=Release && ninja -C build
```

Пакеты для Linux и Windows собирают скрипты из [`desktop-qt/packaging`](desktop-qt/packaging).

## Лицензия

[GPL-3.0-or-later](LICENSE). Сторонние компоненты сохраняют свои лицензии: uTLS
([`core/rv-tls/src/hello/LICENSE-utls.txt`](core/rv-tls/src/hello/LICENSE-utls.txt)), патченные
крейты в [`core/vendor`](core/vendor), флаги [flag-icons](https://github.com/lipis/flag-icons) (MIT),
иконки [Remix Icon](https://github.com/Remix-Design/RemixIcon) (Apache-2.0), шрифт Google Sans Flex (OFL), Wintun.
