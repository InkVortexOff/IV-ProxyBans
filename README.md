# IV-ProxyBans

[![Velocity-CTD](https://img.shields.io/badge/Velocity--CTD-4.4.2-2f6fb3?style=flat-square)](https://repo.velocityctd.com/)
![Minecraft](https://img.shields.io/badge/Minecraft-1.20.3--26.1-3fa34d?style=flat-square)
![Java](https://img.shields.io/badge/Java-25-orange?style=flat-square)
![Version](https://img.shields.io/badge/version-1.0.0-blue?style=flat-square)

Глобальные баны игроков и IP-адресов на всём прокси **Velocity-CTD** от студии **InkVortexOff**. Плагин полностью заменяет конфликтующие серверные `/ban`: одно наказание действует сразу на всех серверах прокси, а единый реестр профилей хранит UUID, все никнеймы и историю IP-адресов.

[Скачать последний релиз](https://github.com/InkVortexOff/IV-ProxyBans/releases/latest) · [Все релизы](https://github.com/InkVortexOff/IV-ProxyBans/releases) · [Сообщить о проблеме](https://github.com/InkVortexOff/IV-ProxyBans/issues)

## Возможности

- **Глобальные баны на всём прокси** — игрок не попадёт ни на один сервер, включая хаб и лимбо.
- **Временные баны** — `/proxytempban` и `/proxytempbanip` с гибким форматом срока: `30m`, `6h`, `7d`, `1d12h`, до 10 лет.
- **Баны по IP** — `/proxybanip`, `/proxytempbanip`, `/proxyunbanip`.
- **Единый реестр профилей и UUID-кеш** — UUID, все никнеймы, история IP, даты первого и последнего входа. Бан действует по UUID и не сбрасывается после смены ника; бан по нику работает даже в offline-режиме через офлайн-UUID.
- **Иммунитет** — право `ivproxybans.immunity` защищает персонал от бана.
- **История наказаний** — баны, временные баны, разбаны и истечение срока с указанием администратора, причины, срока и даты.
- **Chest-меню `/proxybanmenu`** — полноценный сундук 6×9 на стороне прокси: разделы игроков, IP, временных банов и истории, карточки, пагинация и разбан в пару кликов. Не требует Paper-плагинов и дополнительных посредников.
- **Удалённое управление через Telegram и Discord** — уведомления о банах и разбанах, кнопки, слеш-команды, подтверждение действий, TOTP-2FA и разграничение доступа по пользователям/ролям.
- **Гибкая конфигурация** — все сообщения и шаблоны меню на MiniMessage, права, файл хранения, интеграции. Перезагрузка конфигурации командой `/proxybanreload`.
- **Надёжное хранение** — атомарная запись `bans.json`, автовосстановление при повреждении файла, резервная копия.

## Команды

| Команда | Описание |
| --- | --- |
| `/proxyban [ник] [причина]` | Забанить игрока на всём прокси навсегда |
| `/proxytempban [ник] [срок] [причина]` | Временно забанить игрока |
| `/proxyunban [ник]` | Разбанить игрока (снимает и постоянный, и временный бан) |
| `/proxybanip [IP] [причина]` | Забанить IP-адрес |
| `/proxytempbanip [IP] [срок] [причина]` | Временно забанить IP-адрес |
| `/proxyunbanip [IP]` | Разбанить IP-адрес |
| `/proxybaninfo [ник\|IP]` | Показать карточку активного бана |
| `/proxybanhistory [ник\|IP]` | Показать историю наказаний |
| `/proxybancheck [ник\|IP]` | Быстро проверить наличие активного бана |
| `/proxybanmenu [players\|ip\|temp\|history] [страница]` | Открыть chest-меню (для игроков) или чат-меню (для консоли/резерва) |
| `/proxybanreload` | Перезагрузить `config.yml` и перезапустить ботов |

Срок указывается в формате `30s`, `10m`, `2h`, `7d`, `1w`, `1d12h` (поддерживаются русские обозначения `с`, `м`, `ч`, `д`, `н`, `г`).

## Права

| Право | Назначение |
| --- | --- |
| `ivproxybans.admin` | Полный доступ ко всем командам и меню |
| `ivproxybans.immunity` | Иммунитет к банам игрока и IP |
| `ivproxybans.command.proxyban` | `/proxyban` |
| `ivproxybans.command.proxytempban` | `/proxytempban` |
| `ivproxybans.command.proxyunban` | `/proxyunban` |
| `ivproxybans.command.proxybanip` | `/proxybanip` |
| `ivproxybans.command.proxytempbanip` | `/proxytempbanip` |
| `ivproxybans.command.proxyunbanip` | `/proxyunbanip` |
| `ivproxybans.command.proxybaninfo` | `/proxybaninfo` |
| `ivproxybans.command.proxybanhistory` | `/proxybanhistory` |
| `ivproxybans.command.proxybancheck` | `/proxybancheck` |
| `ivproxybans.command.proxybanmenu` | `/proxybanmenu` |
| `ivproxybans.command.proxybanreload` | `/proxybanreload` |

## Установка

1. Скачайте `IV-ProxyBans.jar` со страницы [релизов](https://github.com/InkVortexOff/IV-ProxyBans/releases).
2. Положите jar в папку `plugins/` прокси Velocity-CTD 4.4.2.
3. Запустите прокси. Конфигурация появится в `plugins/ivproxybans/config.yml`, баны — в `plugins/ivproxybans/bans.json`.
4. Настройте права и, при необходимости, интеграции Telegram/Discord.
5. Перезапустите прокси или выполните `/proxybanreload` после правки конфигурации.

Требования: **Velocity-CTD 4.4.2**, **Java 25**. Дополнительные плагины не требуются.

## Chest-меню без посредников

В публичном API Velocity нет методов открытия инвентарей, поэтому плагин работает через внутренний протокольный слой прокси:

- при `/proxybanmenu` игроку отправляются пакеты `OpenWindow` (сундук 6×9, `windowId = 100`), `SetSlot` для 54 слотов и `SetCursorItem`;
- предметы кодируются под версию протокола клиента: legacy-NBT для 1.20.3 и data components (`custom_name`, `lore`, `profile`) для 1.20.5+;
- пакеты `ServerboundWindowClick` и `CloseWindow` перехватываются до бэкенда: клики по окну меню обрабатываются плагином, клики по другим окнам уходят на сервер как обычно;
- после каждого действия панель перерисовывается с новым `stateId` и сбросом курсора.

Поддерживаемые протоколы (11 версий, ID пакетов/материалов/компонентов в `protocol-data.json`):

| Протокол | Версия Minecraft |
| --- | --- |
| 765 | 1.20.3 / 1.20.4 |
| 766 | 1.20.5 / 1.20.6 |
| 767 | 1.21 / 1.21.1 |
| 768 | 1.21.2 / 1.21.3 |
| 769 | 1.21.4 |
| 770 | 1.21.5 |
| 771 | 1.21.6 / 1.21.7 |
| 772 | 1.21.8 |
| 773 | 1.21.9 / 1.21.10 |
| 774 | 1.21.11 |
| 775 | 26.1 |

Для консоли, версий вне списка и при `settings.chest-menu: false` автоматически используется кликабельное меню в чате.

## Telegram и Discord

Включается в секции `integrations` файла `config.yml`:

- **Telegram** — `bot-token`, `chat-ids` для уведомлений, `allowed-user-ids` для управления. Работает через long polling; доступны команды `/panel`, `/info`, `/check`, `/history`, `/ban`, `/tempban`, `/banip`, `/tempbanip`, `/unban`, `/unbanip`, `/confirm`, `/cancel` и inline-кнопки.
- **Discord** — `bot-token` для слеш-команд и кнопок, `webhook-url` для уведомлений, `channel-ids`, `allowed-user-ids`, `allowed-role-ids`. Доступны слеш-команды `/panel`, `/info`, `/check`, `/history`, `/ban`, `/tempban`, `/banip`, `/tempbanip`, `/unban`, `/unbanip`, `/confirm`, `/cancel`.
- **2FA** — необязательный `integrations.remote.totp-secret` (TOTP, 6 цифр, шаг 30 секунд, base32): опасные действия подтверждаются кодом из приложения-аутентификатора.
- **Внимание:** Telegram и Discord могут быть недоступны из Российской Федерации. В этом случае бот не подключится, а в консоли появится предупреждение.

Боты не являются обязательными: без заполненного токена интеграция просто выключена.

## Конфигурация

Основные параметры `config.yml`:

```yaml
settings:
  storage-file: "bans.json"
  default-reason: "Причина не указана"
  max-reason-length: 200
  history-limit: 10
  menu-page-size: 8
  console-name: "CONSOLE"
  chest-menu: true

integrations:
  remote:
    totp-secret: ""
    page-size: 4
  telegram:
    enabled: false
    bot-token: ""
    chat-ids: []
    allowed-user-ids: []
  discord:
    enabled: false
    bot-token: ""
    webhook-url: ""
    channel-ids: []
    allowed-user-ids: []
    allowed-role-ids: []
```

Все сообщения (`messages`), экран кика (`kick`), broadcast-уведомления (`broadcast`), чат-меню (`menu`) и шаблоны chest-меню (`chest`) настраиваются на MiniMessage.

## Сборка из исходников

```bash
mvn clean package
```

Готовый jar появится в `target/IV-ProxyBans.jar`. Для сборки нужны JDK 25 и Maven; зависимости Velocity-CTD подтягиваются из репозитория `repo.velocityctd.com`.

Структура проекта:

- `src/main/java/ru/inkvortex/proxybans/command` — команды плагина;
- `service`, `repository`, `model`, `listener` — баны, профили, история, события входа;
- `menu` — построение панелей меню и чат-меню;
- `gui` — пакетный слой chest-меню (пакеты, кодеки слотов, регистрация в `StateRegistry.PLAY`);
- `bot` — Telegram/Discord-боты, TOTP и удалённые панели;
- `config`, `util` — конфигурация, сообщения и утилиты;
- `src/main/resources/protocol-data.json` — таблицы протоколов Minecraft.

## Автор

Разработано студией **InkVortexOff** для сервера **ProxyCraftMC** в рамках партнёрства **FireStockMC × InkVortexOff**.
