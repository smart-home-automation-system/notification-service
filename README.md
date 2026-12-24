# notification-service

[![CI](https://github.com/smart-home-automation-system/notification-service/actions/workflows/CI.yml/badge.svg)](https://github.com/smart-home-automation-system/notification-service/actions/workflows/CI.yml)
[![Quality Gate Status](https://sonarcloud.io/api/project_badges/measure?project=smart-home-automation-system_notification-service&metric=alert_status)](https://sonarcloud.io/summary/new_code?id=smart-home-automation-system_notification-service)
[![Vulnerabilities](https://sonarcloud.io/api/project_badges/measure?project=smart-home-automation-system_notification-service&metric=vulnerabilities)](https://sonarcloud.io/summary/new_code?id=smart-home-automation-system_notification-service)

![GitHub Release Date - Published_At](https://img.shields.io/github/release-date/smart-home-automation-system/notification-service?style=plastic)
![GitHub Release](https://img.shields.io/github/v/release/smart-home-automation-system/notification-service?style=plastic)


---

![GitHub top language](https://img.shields.io/github/languages/top/smart-home-automation-system/notification-service?style=plastic)
![Java](https://img.shields.io/badge/java-21-yellow?style=plastic)
![SpringBoot](https://img.shields.io/badge/SpringBoot-4.2.1-blue?style=plastic)
[![Coverage](https://sonarcloud.io/api/project_badges/measure?project=smart-home-automation-system_notification-service&metric=coverage)](https://sonarcloud.io/summary/new_code?id=smart-home-automation-system_notification-service)
[![Lines of Code](https://sonarcloud.io/api/project_badges/measure?project=smart-home-automation-system_notification-service&metric=ncloc)](https://sonarcloud.io/summary/new_code?id=smart-home-automation-system_notification-service)

![GitHub issues](https://img.shields.io/github/issues/smart-home-automation-system/notification-service?style=plastic)
![GitHub contributors](https://img.shields.io/github/contributors/smart-home-automation-system/notification-service?style=plastic)
![GitHub pull requests](https://img.shields.io/github/issues-pr-raw/smart-home-automation-system/notification-service?style=plastic)

![GitHub last commit](https://img.shields.io/github/last-commit/smart-home-automation-system/notification-service?style=plastic)
![GitHub commit activity](https://img.shields.io/github/commit-activity/m/smart-home-automation-system/notification-service?style=plastic)

---

# Description

Notification hub for the smart-home-automation-system. It delivers **Discord**
notifications through a Discord bot (`discord4j`), triggered two ways: by consuming alert
and info messages from RabbitMQ, and through a direct HTTP endpoint. Reactive throughout
(Spring WebFlux / Reactor).

Every message is posted on the Discord text channel `alerts` as one **embed**: the level
(`ERROR`, `WARN`, `INFO`) is its title, the text its description, and the bar on the left is
red, yellow or green by the level. The bot needs the "Embed Links" permission on the
channel — without it Discord refuses a message that is an embed and nothing else. The level comes from the `level` message header
(`error` / `warn` / `info`, any case); without it, or with an unknown value, a message from the
alert queue is an `ERROR` and one from the info queue an `INFO`. A text longer than 4096
characters, the limit of an embed description, is cut and marked with `…`. Posting goes over the Discord REST API —
the bot does not keep a gateway session. The channel is named by its Discord id,
`discord.bot.skippy.alerts-channel-id` (environment variable `discord_alerts_channel_id`; in
Discord: developer mode, "Copy Channel ID"). It is mandatory and has no default — the service
does not start without it. The channel is deliberately not looked up by name: listing the
channels makes discord4j decode every channel of the server, and one it cannot decode fails
the delivery (0.3.0 delivered nothing for that reason).

**An alert or an info marked for an SMS** (since HAS-335): a publisher that sets the header
**`sms` to `true`** - `publishAlertSms`, `publishReminderSms` and `publishInfoSms` of the
`NotificationPublisher` of `cholewa-commons` >= 1.13.0 - gets the message posted to Discord as
usual and **then texted to the administrators of the household** with a phone, at home or not:
`ERROR: <message>` (the level as the embed titles it; only GSM characters added, so a message of GSM characters stays one SMS part - a `°` or a Polish letter makes it Unicode, up to three), cut to 160 characters. The header is not
routed by - a marked message lands in the same queue - and a missing header or any other value
means Discord only. For the few messages nobody may miss (a lost grid, a planned outage): an SMS
costs and wakes somebody.

- The SMS goes **after** the Discord post and never holds it back; it goes out **also when Discord
  failed for good**, when it matters most. It never fails the message: no administrator with a
  phone is one WARN, a registry that cannot be read or a refusal of SMSAPI an ERROR line holding
  the text. Nothing is retried (an SMS sent twice costs twice).
- The administrators are read from `GET /home/household` of `database-service` and kept for
  **10 minutes** (a failed read is not kept); each read is logged with their number.
- With the SMS switched off (`household.sms.enabled`) a marked message goes to Discord alone, with a
  WARN.

**The household category** (since 0.5.0, HAS-274) is for the people who live in the house, in
Polish, on a Discord channel of its own (`discord.bot.skippy.household-channel-id`, environment
variable `discord_household_channel_id`, mandatory like the alerts channel). Its payload is the
JSON `HouseholdNotification` of `smart-home-sdk` (1.33.0) - what happened to which device, never a
text: the words are composed here (`HouseholdMessages`), one embed per message with the device as
the title, the sentence as the description, the time of the house (`dd.MM.yyyy HH:mm`) in the
footer and the bar colored by the event. The three appliances of the registry are told by their
Polish names, whatever the case of the registry name (`Washing machine` - `Pralka`, `Dryer` -
`Suszarka`, `Dishwasher` - `Zmywarka`; HAS-285), here with `Pralka`:

| Event | Text | Color |
|---|---|---|
| `appliance finished` | `Pralka skończyła pracę - czas ją opróżnić.` | orange |
| `appliance reminder` | `Pralka wciąż czeka na opróżnienie (przypomnienie <n>).` | dark orange |
| `appliance acknowledged` | `Pralka opróżniona - dziękujemy!`; with the `member` who acknowledged it (since HAS-347): `Pralka opróżniona - potwierdza Liwia. Dziękujemy!` | green |
| `smog warning` (since HAS-430, published by weather-service) | `Smog na zewnątrz: PM10 112 µg/m³, PM2.5 78 µg/m³ - poziom zły. Zamknij okna i nie wietrz.` - "bardzo zły" above 150 of PM10 or 110 of PM2.5 (the GIOS index); without the numbers `Smog na zewnątrz - poziom zły. ...` | amber, red when very bad |
| `smog over` (since HAS-430) | `Powietrze na zewnątrz znów w normie (PM10 35 µg/m³).` | green |
| `doorbell ringing` (since HAS-451, published by gate-service) | title `Domofon`: `Ktoś dzwoni do bramy.` | blue |
| `gate opened` (since HAS-451) | title `Brama`: `Brama otwarta z ekranu domofonu.`; from the application `Brama otwarta z aplikacji - otwiera <member>.`; from a wall panel - the entrance panel or the hall panel, one source (HAS-481, the words since HAS-498) `Brama otwarta z panelu ściennego.` | green |
| `garage gate open cold` (since HAS-472, published by gate-service) | title `Brama garażowa <name>`: `Otwarta od 15 min, a na zewnątrz 7,5 °C - zamknij ją.`; a repeat ends `(przypomnienie <n>)` | red |
| `garage gate open empty house` (since HAS-472) | `Otwarta od 5 min, a w domu nikogo nie ma - zamknij ją.` | red |
| `garage gate open long` (since HAS-472) | `Otwarta od 30 min.` | amber |
| `garage gate closed` (since HAS-472) | `Zamknięta po 42 min.` | green |
| `fire alarm` (since HAS-462, published by safety-service) | title `Alarm pożarowy`: `Czujka dymu w pomieszczeniu: kuchnia - alarm! Sprawdź natychmiast. Jeśli się pali, wyjdź z domu i dzwoń pod 112.` | red |
| `fire alarm over` (since HAS-462) | title `Koniec alarmu pożarowego`: `Czujka dymu w pomieszczeniu: kuchnia - alarm ustał.` | green |
| `load shedding started` (since HAS-522, published by energy-service) | title `Praca na baterii`: `Brak prądu z sieci - dom działa na baterii. Nie używaj płyty indukcyjnej ani piekarnika. Wyłączone: Czajnik, Pralka.` | orange |
| `load shedding device running` (since HAS-522) | title `Praca na baterii`: `Wciąż pracuje: Zmywarka. Zatrzymaj je, jeśli możesz - zostanie wyłączone, gdy skończy pracę.`; more loads `Wciąż pracują: ... - zostaną wyłączone, gdy skończą pracę.` | amber |
| `load shedding over` (since HAS-522) | title `Prąd z sieci wrócił`: `Urządzenia znów włączone: Czajnik, Pralka.` | green |
| `load shedding device cut` (since HAS-566) | title `Praca na baterii`: `Wyłączone po zakończeniu pracy: Zmywarka.` (more loads after commas; none named `Urządzenie wyłączone po zakończeniu pracy.`) | blue |
| `room opening open cold` (since HAS-546, published by heating-service) | title `Drzwi: sanktuarium` (the sensor by its Polish name, the room in front of it left out - `Bedroom window main` is `Okno główne` -, a name not known as it comes; then its room in Polish): `Otwarte od 15 min, a na zewnątrz 7,5 °C - zamknij je.`; a repeat ends `(przypomnienie <n>)` | red |
| `room opening closed` (since HAS-546) | title `Drzwi: sanktuarium`: `Zamknięte po 42 min.` | green |
| `driveway gate open long` (since HAS-551, published by gate-service) | title `Brama wjazdowa` (never the registry name of the gate): `Otwarta od 30 min - zamknij ją.`; a repeat ends `(przypomnienie <n>)` | red |
| `driveway gate closed` (since HAS-551) | title `Brama wjazdowa`: `Zamknięta po 42 min.` | green |
| `sauna started` (since HAS-590, published by sauna-service) | title `Sauna`: `Sauna rozpalona - w kabinie 32,5 °C.` (without a temperature `Sauna rozpalona.`) | orange |
| `sauna ready` (since HAS-590) | title `Sauna`: `Sauna gotowa - w kabinie 72,0 °C.` | green |
| `sauna heating stalled` (since HAS-590) | title `Sauna`: `Sauna się nie nagrzewa (w kabinie 41,0 °C) - dołóż do pieca albo sprawdź drzwi.` | amber |
| `rain started` (since HAS-636, published by weather-service) | title `Deszcz`: `Zaczęło padać o 13:05. Otwarte: okno główne (sypialnia), okno lewe (kino).`; all watched openings closed `... Pilnowane okna są zamknięte.`; a read that failed `... Stanu okien nie udało się odczytać.`; nothing added when the message says nothing of them | blue |
| `rain over` (since HAS-636) | title `Deszcz`: `Przestało padać o 14:15 - spadło 2,3 mm w 1 h 10 min.` (without the amount `... - padało 1 h 10 min.`, without the time `... - spadło 2,3 mm.`) | green |
| `room opening open rain` (since HAS-636) | title `Okno: salon` (as `room opening open cold`): `Otwarte, a pada - zamknij je.` | red |

Any other device keeps its registry name, in sentences without a gendered verb:
`Koniec pracy: <device> - wymaga opróżnienia.`, `Przypomnienie <n>: <device> nadal czeka na
opróżnienie.`, `<device> - potwierdzone, dziękujemy.` (with a member: `<device> - potwierdza <member>. Dziękujemy!`)

A household notification is delivered by every **transport**, all at once
(`HouseholdDispatcher`): Discord, **Web Push** (since HAS-276) and **SMS** (since HAS-275). A
transport that fails never fails the others; it is logged at ERROR with its name. **The smog is never texted**
(HAS-430, owner 2026-11-12): `smog warning` and `smog over` go to Discord and by Web Push only, and their Discord footer
names nobody.

**The intercom** (HAS-451, `smart-home-sdk` 1.22.0) has a Discord channel of its own
(`discord.bot.skippy.intercom-channel-id`, environment variable `discord_intercom_channel_id`, mandatory like the
other two): `doorbell ringing` and `gate opened` go there only - not to the household channel. **A ring is pushed to
every switched-on member of the registry, at home or not** (somebody away may let the caller in), and opens the page
of its `acknowledgePath` on a click; **the opening of the gate is never pushed**; **neither is ever texted**. No
picture - the station gives none.

**A garage gate left open** (HAS-472, `smart-home-sdk` 1.23.0) goes to the intercom channel too: how long it stands
open from `openSince`, the temperature of the cold alarm, the number of a repeat. **The three open events are pushed to
every switched-on member, at home or not** (nobody at home is one of its alarms), tag `garage-gate-<deviceId>` - a
repeat replaces the message of the same gate and sounds again; `garage gate closed` is never pushed. **Only the first
message of an alarm** (`cold`, `empty house`, `reminder` 0) **is texted, to the members of
`household.garage.sms-members`** (environment variable `garage-sms-members`, comma-separated names of the registry -
never written in this repository), at home or not, each switched on with a phone; the Discord footer names them. The
The SMS puts the title before the sentence - `Brama garażowa Kate: Otwarta od 15 min, ...` - which names no gate. The
warning, a repeat and the end are never texted (owner, 2026-11-18). No name set is no SMS of a garage alarm, and a WARN.

**A fire alarm** (HAS-462, `smart-home-sdk` 1.24.0) is the one message nobody may miss. It goes to the household
channel, **is pushed to every switched-on member and texted to every member switched on with a phone, at home or not**
- both `fire alarm` and `fire alarm over`; the Discord footer names who was texted. The detector is told by its Polish
name (`Smoke detector` - `Czujka dymu`, `CO detector` - `Czujka czadu`, `Heat detector` - `Czujka temperatury`; any other
name as it comes) and its `room` in Polish after a colon (`kuchnia`, `pokój Livii`, `łazienka na piętrze` ...); a room
this version of the SDK does not know is read as no room, and the alarm is still told. The SMS puts the title before the
sentence (`Alarm pożarowy: Czujka dymu ...`) - with the Polish letters a Unicode SMS of two parts per member. Tag
`fire-<deviceId>`: the end replaces the alarm of the same detector on the phone, silently.

**Load shedding** (HAS-522, `smart-home-sdk` 1.27.0) - the loads energy-service keeps off while the grid is lost and the
house runs on the battery - goes to the household channel; the subject is the inverter, so the title says what happens
and the loads of `devices` follow a colon, as energy-service names them. **All three are pushed to the members at home**,
tag `load-shedding-<deviceId>` (the end replaces the start silently); **the start and a load still at work are texted to
the members at home** with the title first (`Praca na baterii: Brak prądu z sieci ...`), **the end never**. **A load cut
after its work** (HAS-566, `smart-home-sdk` 1.30.0 - a load named in a `device running` message, cut once its work
finished) **goes to Discord only** - never texted, never pushed, whoever is at home.

**A room opening left open in the cold** (HAS-546, `smart-home-sdk` 1.28.0) - a window or a door of a room, first the door
of sanctum, open while it is cold outside, judged by heating-service - goes to the household channel: the sensor and its
room in the title, how long it stands open from `openSince`, the temperature, the number of a repeat. **The alarm is
pushed to every switched-on member, at home or not**, tag `room-opening-<deviceId>` - a repeat replaces the message of
the same sensor and sounds again; `room opening closed` is never pushed. **Only the first message of the alarm**
(`reminder` 0) **is texted, to the members of `household.room-opening.sms-members`** (environment variable
`room-opening-sms-members`, comma-separated names of the registry - never written in this repository), at home or not,
each switched on with a phone, the title first (`Drzwi: sanktuarium: Otwarte od 15 min, ...`); a repeat and the end are
never texted. No name set is no SMS of a room opening alarm, and a WARN.

**The driveway gate left open** (HAS-551, `smart-home-sdk` 1.29.0) - judged by gate-service - goes to the intercom
channel as `Brama wjazdowa`: how long it stands open from `openSince`, the number of a repeat. **The alarm is pushed to
every switched-on member, at home or not**, tag `driveway-gate-<deviceId>` - a repeat replaces the message before it and
sounds again, a tap opens the page of `acknowledgePath`; `driveway gate closed` is never pushed. **Only the first message
of the alarm** (`reminder` 0) **is texted, to the members of `household.garage.sms-members`** - the list of the garage
alarms, no variable of its own -, at home or not, the title first (`Brama wjazdowa: Otwarta od 30 min - zamknij ją.`); a
repeat and the end are never texted.

**The sauna** (HAS-590, `smart-home-sdk` 1.31.0 - the cabin may report up to 150 °C) - judged by sauna-service, each
event told once a session - goes to the household channel as `Sauna`, whatever the subject, with the temperature of the
cabin at the event. **Pushed to every switched-on member, at home or not**, one tag `sauna-<deviceId>` - ready or not
warming up replaces the start of the session on the phone and sounds again. **Never texted.**

**The rain** (HAS-636, `smart-home-sdk` 1.33.0) - judged by weather-service from its rain gauge - is **told to the
administrators of the household alone** (owner, 2026-12-23): **pushed to the members of the registry with the role
`admin` who are switched on, at home or not** - without one nobody gets a push -, posted to the **technical channel**
`alerts`, not the household one, and **never texted**. Tag `rain-<deviceId>`: the end replaces the start on the phone,
silently; `rain-opening-<deviceId>` for an opening opened while it rains, beside the alarm of the cold of the same
sensor. A tap opens the page of `acknowledgePath`, without one the weather page (`/weather`). The fields each text uses:
`rain started` - `occurredAt` (the start), `openingsKnown`, `devices` (the open openings, each
`<registry name>: <room>` with the room as `RoomName` spells it - `Cinema window left: cinema` - told as
`okno lewe (kino)`; ` (?)` after it for a state not known; 50 characters at most together, a longer one is refused with the
whole message; a name without a room, or with one this version does not know, is still told;
`openingsKnown` true without `devices` is all closed); `rain over` - `occurredAt` (the last rise of the gauge),
`openSince` (the start of the rain), `rainfall` (mm); `room opening open rain` - `subject` (the sensor), `room`.

**SMS** (HAS-275) puts the sentence of the Discord message, cut to 160 characters, on the phones
of the members at home - one SMS per member a message, through SMSAPI (`POST /sms.do`, the
registered sender `smart-home`, `format=json`, `encoding=utf-8`):

- **Who**: the members `presence-service` says are at home who are switched on in the registry
  and have a phone (`GET /home/household` of `database-service`, read into a record of its own so
  that a new room or device kind never fails it). The two reads are cached for 60 s - the SMS and
  the footer of the Discord message ask at the same moment. Nobody at home is no failure; a read
  that fails is, and then no SMS goes out.
- **The Discord message names who the SMS went to** in its footer (`26.10.2026 11:30 · SMS: Ola,
  Jan`); a read that fails or takes more than 5 s leaves the footer as it was.
- **A refusal** (an error object of SMSAPI, with a 4xx or a 200) is logged at ERROR with the
  member and the error code - never the number, the text or the token. Nothing is retried: an SMS
  sent twice costs twice. The calls to SMSAPI are kept out of Logbook.
- **Configuration**: `household.sms.enabled` (on in the shared document, off locally unless
  `SMS_ENABLED=true`, and in the tests), `household.sms.sender` (`smsapi-sender`),
  `household.sms.token` (`smsapi-token`, from the secret `notification`). The service refuses to
  start with SMS on and no sender or token.

**Web Push** (HAS-276) puts the same words on the phones of the members at home, as a
notification of the installed application, also while it is closed (iOS 16.4+, the application
on the home screen, permission granted - the subscription is made by the application, HAS-284):

- **Who**: the members `presence-service` says are at home (`GET /home/presence/residents/presence`),
  each of their browsers that subscribed (`GET /home/push-subscriptions?members=` of
  `database-service`, 20 names a read). Nobody at home is no failure - the Discord channel has
  the message; a presence or database read that fails is, and then no push goes out at all.
- **What**: `{"notification": {title, body, tag, renotify, requireInteraction, data}}` - the shape the service worker
  of Angular shows by itself; a tap opens `data.onActionClick.default.url`, the page where the
  household acknowledges (`acknowledgePath` of the payload; without one `/`, for the rain `/weather`). `tag` is
  `appliance-<deviceId>`, so a reminder replaces the notification of the same appliance, and the
  acknowledgement replaces it without a sound (`renotify: false`). Until it is clicked or closed the
  notification stays on the screen of a desktop browser (`requireInteraction: true`, not for the
  acknowledgement; iOS ignores the option).
- **How**: encrypted per browser by RFC 8291 (`aes128gcm`) and signed by VAPID (RFC 8292), with
  the JDK alone (`WebPushEncryptor`, `VapidSigner`); posted with `TTL` (an hour) and `Urgency: high` - no `Topic`, which
  Apple refuses (`BadWebPushTopic`); the reason a push service gives for a refusal is logged
  (0.6.1). Only hosts of `household.push.allowed-hosts` are posted to (Apple, Google,
  Mozilla, Microsoft); a subscription elsewhere is skipped and logged by its host.
- **A dropped subscription** (404 or 410 from the push service) is removed through
  `DELETE /home/push-subscriptions?endpoint=` of `database-service` (0.19.0).
- **Configuration**: `household.push.enabled` (on in the shared document, off locally and in
  the tests), `household.push.subject` (environment variable `push-subject`, a `mailto:` or
  `https:` address), the VAPID pair `vapid-public-key` / `vapid-private-key` (base64url, as
  `web-push generate-vapid-keys` prints it). The service refuses to start with push on and a
  key, the pair or the subject wrong.


### The household requests by SMS

Since 0.9.0 (HAS-410, epic HAS-407) the service texts the **household requests** - errands one member
writes for another in the dashboard, stored by `database-service` >= 0.22.0 - **every day at 08:00 of the
house**, the first scheduled task of the service:

- The pending requests are read (`GET /home/household/requests?pending=true`: open, not texted yet, of
  every member switched on) and **one SMS goes to each recipient, at home or not**:
  `Zapotrzebowanie na dziś: papier toaletowy (Liwia), żel pod prysznic (Borys)` - the author in brackets
  only when it is not the recipient. A list in Polish is a Unicode SMS (70 characters a part): it is kept
  whole up to 3 parts (201 characters), the rest replaced by `i jeszcze N` - those go out the next day.
- **Only what SMSAPI accepted is marked sent** (`PUT /home/household/requests/sent`), at once after each
  SMS - a pass cut off by its bound of 2 min never leaves a texted request unmarked - so every request is
  texted once. One pass at a time: the manual trigger during the 08:00 pass does nothing. A recipient not in the registry, switched off or without a phone is a WARN and their
  requests stay pending. A marking that fails after an accepted SMS is an ERROR with the ids: that SMS
  goes out once more the next morning.
- SMS only - no Discord, no push. Nothing is retried, as for every SMS here.
- **Configuration**: `household.requests.enabled` (on in the shared document, off locally and in the
  tests), `household.requests.send-at` (a cron of Spring, `0 0 8 * * *`) and `household.requests.zone`
  (`Europe/Warsaw` - the pod runs in UTC). None is a secret. It needs the SMS switched on
  (`household.sms.enabled`); without it the pass is one WARN.
- `POST /home/notification/requests/send` runs the same pass by hand (below).

### The reminders and the announcements of the requests

Since 0.10.0 (HAS-416, `database-service` >= 0.24.0) the household is reminded to tick off what it did, and the
authors are told (owner 2026-11-10):

- **Every minute** the requests ticked off are told to their authors (`GET /home/household/requests/done-to-announce`):
  one message per author, `Zrobione: chleb (Liwia), mleko (Tobiasz)`. A tick by the author is never announced
  (`database-service` marks it at once).
- **At 20:00 of the house** one reminder to each recipient of their open texted requests not reminded today
  (`/to-remind?remindedBefore=<today 00:00>`): `Czy zrobione? Odhacz w aplikacji: chleb (Borys), mleko` - it stays
  on the screen until clicked; then one message to each author of the requests open `stale-after` (3 days)
  after their SMS (`/stale?sentBefore=`): `Wciąż otwarte: chleb (Liwia)` - once; a request written for oneself is
  marked without a word (its author is reminded every evening).
- **Web Push to that member's browsers, at home or not**; an SMS only when no browser took it (none subscribed,
  or every one failed) and the member has a phone - nobody is left without the message. A tap opens My room.
- **What a message carried is marked at once** (`PUT /home/household/requests/done-announced`, `/reminded`,
  `/stale-announced`); a message that failed is not, and goes again - an announcement the next minute, a
  reminder the next evening. An author not in the registry, switched off, or with no browser and no phone is
  marked as told with a WARN (or would be asked for every minute forever); a reminder of such a recipient is
  only a WARN. One pass at a time each; the words are never logged.
- **Configuration**: `household.requests.remind-at` (`0 0 20 * * *`), `announce-every` (`60s`, 10 s to 10 min)
  and `stale-after` (`3d`, 1 to 30 days), in `household.requests.zone`, scheduled with
  `household.requests.enabled`. `POST /home/notification/requests/announce` and `/remind` run the passes by hand - `/remind` by day reminds everybody for that day, and the evening pass then reminds nobody.

### The reminders of the waste collections

Since 0.21.0 (HAS-626, epic HAS-622, `database-service` >= 0.31.0) the household is reminded of every waste
collection day twice, **each reminder once** (owner 2026-12-22) - no repeat when nobody confirmed, nothing on the
morning of the collection. A pass every 5 minutes reads the collection days of the next 14 days
(`GET /home/household/waste/collections?from=&to=`):

| Reminder | Goes | Channels | Example |
|---|---|---|---|
| advance, a regular day | 09:00 - 20:00, two days before | Web Push, an SMS only without a browser that took it | `W poniedziałek (11.01) odbiór odpadów: zmieszane, segregowane, bio.` |
| advance, a day of bulky waste or textiles alone | 09:00 - 20:00 on the latest Saturday at least two days before | Web Push and SMS | `W sobotę (24.04) odbiór gabarytów. Bez AGD, RTV, opon i odpadów poremontowych - te przyjmuje PSZOK.` |
| evening | 19:00 - 22:00 on the day before; never once the bins are confirmed put out | Web Push and SMS; the push stays on the screen | `Jutro odbiór odpadów: zmieszane, segregowane, bio. Wystaw je do 7:00 i potwierdź w aplikacji.` |

- **To the members named in `database-service`** (`GET /home/household/waste/recipients`), at home or not. One not in
  the registry, switched off, or with neither a browser nor a phone is a WARN; no recipient at all is one WARN a
  pass that had something to send.
- **The day is marked** (`PUT /home/household/waste/collections/{date}/reminded?kind=advance|evening`) once at least
  one recipient took the message; one it failed for is an ERROR and is not retried. A reminder nobody took is tried
  again by the next pass until its last time. After a marking that failed the next pass repeats the marking alone,
  never the message - only a restart in between may send it once more.
- **The schedule of the next year missing**: at 09:00 on 1 and 15 December a WARN on the technical Discord channel
  while no collection of the next year is stored.
- **Configuration**, all optional and none a secret: `household.waste.enabled` (on in the shared document, off
  locally and in the tests), `check-every` (`5m`, 1 to 30 min, the unit written), `advance-at` / `advance-until`,
  `evening-at` / `evening-until` (quoted in YAML; a window shorter than `check-every` stops the start),
  `schedule-check-at` (a cron of Spring) and `zone` (`Europe/Warsaw`).
  `POST /home/notification/waste/remind` runs the pass by hand.

# API

Base path `/home/notification` (`spring.webflux.base-path`). The endpoint is not routed by
`api-gateway-service`, so it is reachable only from inside the cluster.

| Method | Path | Description |
|---|---|---|
| `GET` | `/home/notification/skippy?message=<text>&level=<error\|warn\|info>` | Send `message` to the Discord `alerts` channel; `level` is optional and defaults to `info`. With `sms=true` (since HAS-335) the path of a marked message: the post, then `<LEVEL>: <message>` by SMS to the administrators of the household. Returns `200 OK`; the `message` query parameter is required (`400 Bad Request` when missing); `409` for `sms=true` while the SMS is switched off; `502 Bad Gateway` when Discord refuses the request (a wrong channel id included). |
| `POST` | `/home/notification/requests/announce` | The announcements of the requests ticked off by hand (since 0.10.0, HAS-416): runs the pass of the minute once and answers `202 Accepted` with `{"messages": <delivered>, "marked": <requests marked>}`. Not routed. Never fails. |
| `POST` | `/home/notification/requests/remind` | The evening pass by hand (since 0.10.0, HAS-416): the reminders of the recipients not reminded today and the announcements of the requests still open, as at 20:00; `202 Accepted` with `{"messages", "marked"}`. Not routed. Never fails. |
| `POST` | `/home/notification/requests/send` | The SMS of the household requests by hand (since 0.9.0, HAS-410) - the check of the minute after a deploy: runs the pass of 08:00 once - every member with a pending request is texted - and answers `202 Accepted` with `{"sms": <accepted>, "marked": <requests marked sent>}`. Not routed by the gateway (a port-forward). Never fails: what went wrong is in the log; with the SMS switched off it texts nothing and answers `0`. |
| `POST` | `/home/notification/waste/remind` | The reminders of the waste collections by hand (since 0.21.0, HAS-626): runs the pass once - only what is due at that moment and not marked goes, to real people - and answers `202 Accepted` with `{"messages": <members reached>, "marked": <reminders marked>}`. Not routed. Never fails. |
| `GET` | `/home/notification/skippy?category=household&event=<event>&subject=<device>&reminder=<n>&member=<name>&source=<source>` | The smoke test of the household channel (since 0.5.0): a household notification of a made-up device, worded as the queue words one and posted to the household channel - **Discord only** by default, never the push. With `sms=true` (since HAS-275) the same words also go by SMS to the **administrators** of the household, at home or not - one SMS to the owner, never to every member. `event` defaults to `appliance finished`, `subject` to `Zmywarka` (3-50 characters), `reminder` to `0` (0-10); `member` (3-50, optional, HAS-347) names who acknowledged it. `event=smog` (since HAS-430) is a sample `smog warning` of the air quality sensor (PM10 112, PM2.5 78) - Discord only, `sms=true` with it is a `400`. `event=garage` (since HAS-472) is a sample `garage gate open cold` of a gate `Test` (open 15 min, 7.5 °C) on the intercom channel - Discord only, `sms=true` with it is a `400`. `event=driveway` (since HAS-551) is a sample `driveway gate open long` (open 30 min) on the intercom channel - Discord only, `sms=true` with it is a `400`. `event=fire alarm` and `event=fire alarm over` (since HAS-462) are a sample alarm and its end of a `Smoke detector` of the kitchen - with `sms=true` texted to the administrators alone, never to every member as the real alarm is. `event=load shedding started`, `load shedding device running` and `load shedding over` (since HAS-522) are samples of the `SOLAX` inverter with two loads cut, one still at work and three switched back on - with `sms=true` the first two texted to the administrators as the real SMS reads (the title first), the end a `400`. `event=load shedding device cut` (since HAS-566) is a sample of the dishwasher cut after its work - Discord only, `sms=true` with it is a `400`. `event=room opening open cold` and `room opening closed` (since HAS-546) are a sample alarm (open 15 min, 7.5 °C) and its end (after 42 min) of the `Door` of sanctum - with `sms=true` the alarm texted to the administrators alone, the end a `400`. `event=sauna started`, `sauna ready` and `sauna heating stalled` (since HAS-590) are samples of the `Sauna` with its cabin at 32.5, 72.0 and 41.0 °C - Discord only, `sms=true` with any of them is a `400`. `event=rain started`, `rain over` and `room opening open rain` (since HAS-636) are samples of the `Weather station` (two openings left open; 2.3 mm in 70 minutes) and of the `Window` of the living room, posted to the technical channel `alerts` - Discord only, `sms=true` with any of them is a `400`. `event=doorbell` (since HAS-451) is a sample `doorbell ringing`, posted to the intercom channel - as is `event=gate opened` (with `source=screen`, `dashboard` or `panel` - HAS-481 -, another is a `400`); `sms=true` with either is a `400`. `200 OK`; `400` for an unknown event or a bound broken; `409` for `sms=true` while the SMS is switched off; `502` when Discord refuses. |

# Messaging

Consumes from RabbitMQ (virtual host `/notification`). The headers exchange `notification`,
the queues and their bindings (`category` + `env`) are pre-declared by the RabbitMQ
infrastructure — this service only consumes.

| Queue | Property | Payload | Handler |
|---|---|---|---|
| `notification.prod.alert` / `notification.dev.alert` | `rabbit.alert.queue` | `String` (plain text), optional headers `level` (default `error`) and `sms` (`true`: also an SMS, HAS-335) | `RabbitNotificationConsumer#consumeAlertMessage` |
| `notification.prod.info` / `notification.dev.info` | `rabbit.info.queue` | `String` (plain text), optional headers `level` (default `info`) and `sms` (`true`: also an SMS, HAS-335) | `RabbitNotificationConsumer#consumeInfoMessage` |
| `notification.prod.household` / `notification.dev.household` | `rabbit.household.queue` | JSON `HouseholdNotification` (since 0.5.0); a payload that is not the model, or breaks its bounds, is logged at ERROR and acknowledged | `RabbitNotificationConsumer#consumeHouseholdMessage` |

The `dev` queues are used in the `local` profile. Publishers send `text/plain`; the only one
today is `heating-service`, which reports temperature sensors that stopped reporting.

Each queue has a listener of its own; alert and info differ only in the default they give a message
that names no `level` (or an unknown one), household reads JSON and dispatches by every transport. Both return `Mono<Void>` and delegate to
`NotificationMessageService#processMessage`, which posts the text on Discord and retries a
failed delivery four times with a backoff starting at 5 s. Only what another attempt can change is retried: a
5xx from Discord and network failures. A wrong channel id, a rejected token or a message
Discord refuses is not. When the retries are used up, or there are none, the
listener logs the message text at ERROR and acknowledges it: handing it back to the broker
would redeliver it immediately, in a loop, for as long as Discord is unreachable. The queues
keep a message for one hour, so a notification published while the service is down for longer
is lost.
