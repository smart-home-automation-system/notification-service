# notification-service

The way out of the system to a human: it takes notifications from RabbitMQ and posts them on
Discord through a bot (`discord4j`). Reactive (WebFlux), Java 21, Spring Boot 4.2.1, Maven.
Docker image `magikabdul/notification-service`; the pom keeps `0.0.1-SNAPSHOT`, the released
version comes from the git tag.

Part of the smart-home-automation-system organization — org-wide conventions, the
repository map and working rules come from the workspace-level context
(`organization-repository/claude/organization.md`). The user writes the code in this
repository themselves; Claude's default role here is analysis, code review and security
review.

## Role in the system

- Consumes: `notification.prod.alert` and `notification.prod.info` on the `/notification`
  virtual host (`notification.dev.*` in the `local` profile). Both are bound to the headers
  exchange `notification` by `category` and `env`; the exchange, the queues and the bindings
  are declared by the broker definitions in `deployment-tools`, not by this service.
- Publishers: `heating-service`, `boiler-service`, `weather-service`, `light-service`,
  `blinds-service`, `amx-service`. The payload of alert and info is plain text — those
  listeners take a `String` and there is no JSON converter.
- **Since HAS-274 also `notification.prod.household`** (`notification.dev.household` locally):
  the JSON `HouseholdNotification` of `smart-home-sdk` 1.15.0, read with the `JsonMapper` of
  Spring Boot into the model and validated (`HouseholdNotificationReader`), worded in Polish
  here (`HouseholdMessages`) and delivered by every `HouseholdTransport` (`HouseholdDispatcher`).
  Publisher: `appliance-service` (since its 0.3.0).
- **Since HAS-410 the SMS of the household requests** (package `household.requests`), the first
  `@Scheduled` task - see Specifics. **Since HAS-626 the reminders of the waste collections** (package
  `household.waste`).
- Calls: the Discord REST API. Alerts and infos go to the text channel `alerts`, the household
  category to a channel of its own; both are configured by id. **Since HAS-276 also**, for the
  Web Push of the household category: `presence-service` (`GET /home/presence/residents/presence`)
  and `database-service` (`GET` / `DELETE /home/push-subscriptions`) over k8s DNS
  (`internal.service.*`), and the push services of `household.push.allowed-hosts`. **Since HAS-275**
  for the SMS: `GET /home/household` of `database-service` (the phones) and SMSAPI
  (`https://api.smsapi.pl/sms.do`). **Since HAS-626** `/home/household/waste/**` of `database-service` >= 0.31.0.
- `GET /home/notification/skippy?message=` sends a text by hand, and `?category=household` a
  household test message to the household channel (Discord only; with `sms=true` also an SMS to the
  administrators, HAS-275; on the alert call too since HAS-335). It is deliberately **not**
  routed by `api-gateway-service`.
- Uses libraries: `smart-home-sdk` 1.33.0 (the three rain events, `rainfall` and `openingsKnown` - HAS-636; 1.32.0, `WasteCollection` and `WasteFraction` - HAS-626; 1.31.0, the three `sauna ...` events and `temperature` up to 150 - HAS-590; 1.30.0, `load shedding device cut` - HAS-566; 1.29.0, the two `driveway gate ...` events - HAS-551; 1.28.0, the two `room opening ...` events - HAS-546; 1.27.0, the three `load shedding ...` events and `devices` - HAS-522; 1.25.0, `GateOpenSource.panel` - HAS-481; 1.24.0, a fire alarm and its `room` - HAS-462; 1.23.0, a garage gate left open, `openSince` / `temperature` - HAS-472; 1.22.0, the doorbell and the gate, `source` - HAS-451; the household models, since HAS-274; `member` since HAS-347; 1.15.0 since HAS-335; `MemberRequest` of 1.17.0 since HAS-410; its marks of 1.19.0 since HAS-416; the smog events and `pm10` / `pm25` of 1.21.0 since HAS-430) and
  `cholewa-commons` (2.0.0 since HAS-498 - with Spring Boot 4.2.0 and `spring-boot-starter-rabbitmq` in place of `spring-boot-starter-amqp`; 1.14.0 since HAS-430; 1.13.0 since HAS-335; 1.12.0 since HAS-276; 1.11.0 since HAS-274). The `WebClient`s of the push
  transport are built from the injected builder, so the Logbook filter of the library logs them
  with the `traceId` - there is no own `LogbookClientHandler`, and none may be added (every call
  would be logged twice); five `@Scheduled` tasks since HAS-626 (the requests SMS since HAS-410, the announcements and the evening reminder
  since HAS-416, the waste reminders and the check of their next year,
  each bounded with `ScheduledPass` of the library). Of what the library
  auto-configures, the error handling, `DownstreamErrors` and the name of the RabbitMQ connection
  are used (see Specifics); its `NotificationPublisher` is opt-in and stays off — this service is the
  consumer of the notifications. There is no database. The English Bean Validation messages
  word the constraints of a household payload that breaks the model (they go to the log) and
  of `DiscordBotConfig`, validated at startup, where the JVM locale still decides (the accepted
  exception of the org rule).

## Build & run

- Build + tests: `mvn verify`
- Local run: `home,local` Spring profiles, port `6003` (Actuator `8003`); in-cluster port
  `6200`, Actuator `8200`. Needs a RabbitMQ broker, the bot token
  (`discord_bot_skippy_token`) and the three channel ids (`discord_alerts_channel_id`,
  `discord_household_channel_id`, `discord_intercom_channel_id` since HAS-451 - all mandatory).

## Specifics

- **A notification is one embed colored by its level** (`NotificationLevel`: `ERROR` red,
  `WARN` yellow, `INFO` green): the level is the title, the text the description, and there
  is no plain content. That is the owner's choice after seeing both: 0.4.0 posted the text as
  content with a bare level box under it, which read poorly. The price is known — the bot
  needs "Embed Links" on the channel (it has it; without it Discord refuses the message as
  empty), and a push notification may preview less than it would of plain content. The
  level is read from the `level` message header; a missing or unknown one falls back to the
  queue's own — alert → `ERROR`, info → `INFO` — because a notification with the wrong color
  is worth more than one not delivered. Both listeners live in `RabbitNotificationConsumer` since HAS-179,
  as two thin methods over one chain — **two listeners on purpose, do not merge them into one
  on both queues**. That was tried in the same task (the queue read from
  `AmqpHeaders.CONSUMER_QUEUE`) and dropped in review: one container only warns when one of
  its queues is missing and keeps consuming the other, a publisher can overwrite that header
  (the header mapper copies the message's own headers over it, so `amqp_consumerQueue` on the
  wire would repaint an alert green), and a restart of the shared channel redelivers the
  unacknowledged messages of both queues. A blank text is replaced by a placeholder, and the
  description is cut at 4096 characters, by code points:
  Discord answers a longer one with 400, and a 400 is not retried.
- **The bot never opens a gateway session.** `DiscordBotService` uses the REST side of
  `DiscordClient` only. Until HAS-94 it called `skippy.login()` for every message and never
  logged out, so every message left one more websocket behind.
- **The channel is configured by id, never looked up by name** (`discord.bot.skippy.alerts-channel-id`).
  0.3.0 listed the server's channels to find `alerts`, and delivered nothing: discord4j 3.3.2
  could not decode one of the channels (`Optional cannot be cast to Id` in `ChannelData`),
  which failed the whole listing — in production, on the first alert, because no test talks
  to Discord. Posting to a known id decodes only the reply to the post. Do not bring the
  lookup back, and treat any new discord4j call that returns server data the same way.
- **A discord4j `ClientException` is answered with 502 by `GET /skippy`**, with the status only
  — its message carries the request and Discord's whole reply. It is the only exception with a
  processor of its own: `NotificationException` ("channel not found") went in HAS-179, nothing
  had thrown it since the channel is configured by id.
- **Delivery is retried in the service, not by the broker** (`NotificationMessageService`:
  four retries, backoff from 5 s; only a 5xx from Discord and network failures are
  retried, everything else would fail the same way again — the check walks the causes,
  because discord4j reports a 5xx wrapped in the "retries exhausted" of its own attempts). The listeners then swallow the error on purpose: a
  listener returning `Mono` that signals an error makes the container hand the message back,
  and the broker redelivers it at once — a tight loop for as long as Discord is down. When
  the retries are used up the message text is logged at ERROR; from then on the log is the
  only copy. An exception *thrown* on the way is the same trap: it would leave the listener
  method and start the same loop. `DiscordBotService.sendMessage` therefore defers the
  building of its request, and the listener chain defers its call into the service as well;
  the ERROR line names the class of the exception, because a fault of the service itself
  often has no message.
- **An alert or info marked `sms: true` is also texted** (HAS-335, the `...Sms` methods of
  `cholewa-commons` 1.13.0) - what is easy to break:
  - The header is read by both listeners like `level` (`"true"` in any case and stripped; anything
    else, or none, is Discord only). It is not routed by: the broker definitions are unchanged.
  - **Discord first, then the SMS** (`NotificationMessageService`): the SMS never holds the post back,
    and it goes out **also when Discord failed after its retries** - then the error of Discord is still
    signalled, so the listener logs the text at ERROR as before. Keep the `onErrorResume` before the
    `then`: the other way round a Discord failure would skip the SMS.
  - **To the administrators with a phone, at home or not** (`MarkedNotificationSms`, the same rule as
    the smoke test of HAS-275 - `SmsRecipients.administratorsOf`), not the members at home of the
    household category: a lost grid concerns the owner wherever they are. The list is cached **10 min**
    (`Mono.cache`, a failed read not kept); every read is logged with the number of administrators -
    the proof of the registry read in the log.
  - **It never fails**: no administrator with a phone is one WARN, the registry or SMSAPI failing an
    ERROR line with the text; nothing is retried (the task text said "retried like Discord", the rule of
    `SmsApiClient` since HAS-275 - an SMS sent twice costs twice - won). SMS switched off: a WARN,
    Discord only.
  - The text is `<LEVEL>: <message>`, cut to 160 code points with `...` (`SmsText.of(level, message)`): no
    brackets (a GSM escape each) and no `…` (Unicode, 70 a part) - a message of GSM characters stays one part; one `°` or Polish letter in it makes it Unicode, up to three.
- **The queues have a one-hour TTL**, so a notification published while this service is down
  for longer is gone. Publishers that care repeat it themselves (`heating-service` reminds
  every 24 h).
- **`.contextCapture()` is the last operator of the listener chain**, shared by both listeners, and has to stay there
  — Spring AMQP does not put the listener observation into the reactor context, so without it
  everything a message triggers is logged without a `traceId`.
- **The RabbitMQ connection is named after the pod** (HAS-106): the broker shows
  `notification-service-<pod id>`, which tells the old pod from the new one during a rollout.
  `HOSTNAME` is taken only when it starts with `spring.application.name` and a dash — outside
  the cluster it is missing, empty, a workstation or a container id, and the name is then
  `notification-service-local`. **Since HAS-206 the service has no code for it**: the
  `ConnectionNameStrategy` comes from `cholewa-commons` (`RabbitConnectionNameAutoConfiguration`,
  bean `cholewaPodConnectionNameStrategy`, on by default) and Spring Boot hands it to the
  connection factory it configures; `RabbitConfig` is gone. A `ConnectionNameStrategy` bean
  declared here would silently replace the library's. `RabbitConnectionNameTest` pins what the
  library cannot know — that in the context of this service its strategy is the one the
  auto-configured `CachingConnectionFactory` holds, what the name is, and that no
  `NotificationPublisher` exists.
- **The household category** (HAS-274) - what is easy to break:
  - **A third listener with a container of its own** (`consumeHouseholdMessage`), for the reasons
    of the two above. It acknowledges every message: a payload that is not the model, or breaks
    its bounds, is logged at ERROR (`InvalidHouseholdNotificationException`) - another delivery
    would fail the same way; the dispatcher swallows what a transport failed. **The queue has to
    exist**: Spring AMQP treats a missing queue as fatal for its container, so a broker without
    `notification.<env>.household` (definitions before 1.4.0, HAS-273 - an old backup, a fresh
    kind cluster) stops the start of the service, the local run on `notification.dev.household`
    included.
  - **The words are composed here, never carried in the payload**, and they are the owner's call
    made on a real message (the lesson of HAS-94): `HouseholdMessages`, written out in
    `HouseholdMessagesTest`. The switch names every `HouseholdEvent` - a value added to the SDK
    stops the compiler there. The reminder says its number only: the payload does not carry how
    many there will be. **The three appliances are told by their Polish names** (HAS-285, owner
    2026-10-26: `POLISH_NAMES` maps `Washing machine` / `Dryer` / `Dishwasher` and the Polish names
    themselves, whatever the case, to `Pralka` / `Suszarka` / `Zmywarka`): all three feminine, so
    their sentences say what the appliance did (`Pralka skończyła pracę - czas ją opróżnić.`). The
    registry stays English (the owner's naming rule). **Any other subject is used as it comes** -
    Polish of any gender or English - so no sentence puts a gendered verb next to it (`Koniec pracy:
    <device> - ...`, the review of HAS-274: `Dishwasher zakończyła` read badly). **Who acknowledged it**
    (HAS-347, `member` of smart-home-sdk 1.14.0, sent by appliance-service from the profile of the
    application) stands after the verb - `... - potwierdza Liwia. Dziękujemy!` - so the name needs no
    declension and no gender; a missing or blank one keeps the sentence without anybody, and only the
    acknowledgement names anybody. A new appliance with
    a Polish name of another gender gets its own sentences, not a place in the map.
  - **The smog** (HAS-430, `smog warning` / `smog over` of smart-home-sdk 1.21.0, published by weather-service): the
    title is the sensor as the registry names it, the words quote `pm10` / `pm25` (left out when the payload has
    none); "bardzo zły" in red above `PM10_VERY_BAD` (150) or `PM25_VERY_BAD` (110) - the GIOS index, computed here,
    the payload carries the values only - otherwise "zły" in amber; the end in the green of the acknowledgement.
    **Never texted** - an event-level rule (`HouseholdMessages.isSmog`, answered by `SmsHouseholdTransport.carries`), not a
    setting (owner, 2026-11-12) - the dispatcher does not hand the smog to the SMS and logs "not carried by [sms]",
    never "delivered by [sms]" (0.11.1; 0.11.0 logged it as delivered); the Discord footer names nobody. The smoke test `event=smog` is a sample warning,
    refused with `sms=true`.
  - **The intercom** (HAS-451, `doorbell ringing` / `gate opened` of smart-home-sdk 1.22.0, published by gate-service -
    HAS-452): told by what it is - title `Domofon` / `Brama`, never the registry names of the station and the Shelly;
    an opening says where from (`source` screen / dashboard, `member` after the verb, no declension; panel - a wall panel, the entrance
    panel at the door or the hall panel upstairs under one source, `Brama otwarta z panelu ściennego.` since HAS-498), a missing source `Brama otwarta.`. **A channel of its own** (`intercom-channel-id`; `DiscordBotService.sendHouseholdMessage`
    picks the channel by the event - one embed for all). **Never texted** (`isIntercom`, answered by
    `SmsHouseholdTransport.carries`), so its footer names nobody and the recipients are not asked. **The ring is pushed
    to every switched-on member of the registry, at home or not** (`WebPushHouseholdTransport.recipientsOf`, the
    owner 2026-11-16: somebody away may let the caller in) - a registry that cannot be read fails the transport, never a
    push to the members at home instead; tag `doorbell-<deviceId>`, it sounds again and stays on the screen; the page
    of `acknowledgePath` (the gate page, set by gate-service). **The opening is never pushed** (`carries`). The smoke
    test `event=doorbell` (or any intercom event) posts to the intercom channel, refused with `sms=true`; `source=` gives
    a sample `gate opened` its source (screen, dashboard, panel - HAS-481), another is a `400`. No picture -
    the station gives none (HAS-444).
  - **A garage gate left open** (HAS-472, the four `garage gate ...` events of smart-home-sdk 1.23.0, published by
    gate-service - HAS-475): on the intercom channel (`isIntercom` covers them, `isGarageGate` tells them), title
    `Brama garażowa <name>` - the registry name after the noun, no declension -, how long open from `openSince`, the
    temperature of the cold alarm in the decimal comma, the repeat number. **`isTexted` is the one rule of the SMS**
    (the transport and the Discord footer ask it): never the smog and the intercom, of a garage gate only the first
    message of an alarm (`reminder` 0). **`SmsRecipients.of(notification)` picks who**: for a garage alarm the members of
    `household.garage.sms-members` (`GarageProperties`, the names from the manifest - never in the repository), at home
    or not, read from the registry for each alarm, never cached; for everything else the members at home, cached as
    before. None of them switched on with a phone is a WARN. **Push**: the three open events to every switched-on member
    at home or not (`toEverybody`, the rule of the ring), `garage gate closed` never; tag `garage-gate-<deviceId>`.
    Smoke test `event=garage` (Discord only).
  - **A fire alarm** (HAS-462, `fire alarm` / `fire alarm over` of smart-home-sdk 1.24.0, published by safety-service -
    HAS-461): on the household channel, title `Alarm pożarowy` / `Koniec alarmu pożarowego`; the detector by its Polish
    name (`DETECTOR_NAMES`: the three kinds of the registry, `Smoke detector` - `Czujka dymu`; any other name as it comes)
    and the room of the payload after a colon (`roomInPolish` - the nominative, an exhaustive switch over `RoomName`, so a
    room added to the SDK stops the compiler; `HouseholdMessagesTest` writes every name out), a missing room left out. The
    words are the owner's call on a real message. **Both events go to everybody, at home or not**: `SmsRecipients.of` texts
    every member switched on with a phone (the registry read for each message, never cached; nobody is a WARN), the SMS
    puts the title first (`SmsText.titled` - with the Polish letters two Unicode parts a member), the Discord footer names
    them; the push goes to every switched-on member (`toEverybody`), tag `fire-<deviceId>`, the end replaces the alarm
    silently (`isQuiet`). **A room this version does not know is read as no room** (`HouseholdNotificationReader`, a
    deserializer of `RoomName` on a copy of the mapper, a WARN): this service reads no registry, so it is not among the
    services that move to a new SDK first, and a new room must never drop an alarm. Smoke test `event=fire alarm` /
    `fire alarm over` (a smoke detector of the kitchen), with `sms=true` to the administrators alone.
  - **Load shedding** (HAS-522, `load shedding started` / `load shedding device running` / `load shedding over` of
    smart-home-sdk 1.27.0, published by energy-service - HAS-525; epic HAS-520): on the household channel, title `Praca na
    baterii` / `Prąd z sieci wrócił` - the subject is the inverter, never read as an appliance (`isLoadShedding` is asked
    before the Polish names); the loads of `devices` after a colon as energy-service names them, blank ones left out, the
    verb of a load still at work agreeing in number only. The start puts the warning about the hob and the oven before the
    list, so a cut SMS keeps it. **Texted**: the start and a load still at work, to the members at home (the default
    recipients), title first; **the end never** (`isTexted`). **Pushed**: all three to the members at home, one tag
    `load-shedding-<deviceId>` - a load still at work replaces the start on the phone, the end replaces it silently
    (`isQuiet`). **The SMS text is one rule** (`SmsText.of(notification, message)`): the transport and the smoke test
    (`SmsSmoke`) put the title first for a garage gate, a fire alarm and load shedding, so the smoke test texts what a real
    message sends; the smoke test refuses `sms=true` for whatever `isTexted` refuses and for the intercom channel.
    Smoke test `event=load shedding started` / `device running` / `over` (the `SOLAX` with sample loads). **A load cut
    after its work** (HAS-566, `load shedding device cut` of smart-home-sdk 1.30.0 - a load named in a `device running`
    message, cut once its work finished; `devices` the loads of one pass, `reminder` 0): title `Praca na baterii`,
    `Wyłączone po zakończeniu pracy: <loads>.` ("wyłączone" fits one load and more; none named `Urządzenie wyłączone po
    zakończeniu pracy.`), blue - nobody has to act. **Discord only** (owner 2026-11-30): never texted (`isTexted`), never
    pushed (`carries`), whoever is at home, so its footer names nobody; smoke test `event=load shedding device cut`
    (the dishwasher), `sms=true` refused. Must run
    before energy-service publishes: an event this version does not know fails the payload of that message alone (an
    ERROR), never another one.
  - **A room opening left open in the cold** (HAS-546, `room opening open cold` / `room opening closed` of
    smart-home-sdk 1.28.0, published by heating-service - HAS-547; epic HAS-543): on the household channel (not the
    intercom), the rules of the garage gate. Title the sensor and its room after a colon - `Drzwi: sanktuarium`
    (`OPENING_NAMES`: `Door` / `Window` of the registry to `Drzwi` / `Okno`, any other name as it comes; both Polish
    names take "otwarte" and "zamknij je", so no other form is needed), a missing room left out; how long open from
    `openSince`, the temperature in the decimal comma (a missing one "jest zimno", as for the garage), the repeat number;
    the end says after how long. `isRoomOpening` is asked before the Polish names of the appliances. **Texted**: only the
    first message of the alarm (`reminder` 0) to the members of `household.room-opening.sms-members`
    (`RoomOpeningProperties`, manifest `room-opening-sms-members` - names never in the repository), at home or not, read
    from the registry for each alarm (`SmsRecipients.namedFor` picks the garage or the room opening list), the title first;
    none of them switched on with a phone is a WARN; a repeat and the end never. **Pushed**: the alarm to every
    switched-on member at home or not (`toEverybody`), the end never (`carries`); tag `room-opening-<deviceId>`. Smoke
    test `event=room opening open cold` / `room opening closed` (the `Door` of sanctum), `sms=true` to the
    administrators alone, refused for the end. Must run before heating-service publishes.
  - **The driveway gate left open** (HAS-551, `driveway gate open long` / `driveway gate closed` of smart-home-sdk 1.29.0,
    published by gate-service - HAS-552..554; epic HAS-548): on the intercom channel (`isIntercom` covers them,
    `isDrivewayGate` tells them - never a garage gate), title `Brama wjazdowa` - never the registry name of the gate (there
    is one driveway gate); the alarm `Otwarta od <time> - zamknij ją.` with the repeat number in red, the end `Zamknięta
    po <time>.` in green, how long open from `openSince`. **Texted as a garage alarm** (owner 2026-11-28): only the first
    message of the alarm (`reminder` 0) to the members of `household.garage.sms-members` - the same list, no property of
    its own -, at home or not (`SmsRecipients.namedFor`), the title first; a repeat and the end never. **Pushed**: the
    alarm to every switched-on member at home or not (`toEverybody`), the end never (`carries`); tag
    `driveway-gate-<deviceId>`, a repeat replaces the one before; opens the page of `acknowledgePath`. Smoke test
    `event=driveway` (Discord only, refused with `sms=true` as every intercom sample). Must run before gate-service
    publishes.
  - **The sauna** (HAS-590, `sauna started` / `sauna ready` / `sauna heating stalled` of smart-home-sdk 1.31.0, published
    by sauna-service - HAS-591..596; epic HAS-588): information, none an alarm, each told once a session, `reminder` 0,
    `deviceId` the cabin probe (138). On the household channel, title `Sauna` whatever the subject (`isSauna` is asked
    before the Polish names of the appliances), the temperature of the cabin in the decimal comma - a missing one left
    out: `Sauna rozpalona - w kabinie 32,5 °C.` in orange, `Sauna gotowa - w kabinie 72,0 °C.` in green, `Sauna się nie
    nagrzewa (w kabinie 41,0 °C) - dołóż do pieca albo sprawdź drzwi.` in amber. **Never texted** (`isTexted`), so its
    footer names nobody. **Pushed** to every switched-on member at home or not (`toEverybody`), one tag `sauna-<deviceId>`
    - ready or stalled replaces the start of the session and sounds again. The reader validates: 1.31.0 widened
    `temperature` to 150, an older SDK refused a ready cabin. Smoke test `event=sauna started` / `sauna ready` / `sauna
    heating stalled` (32.5 / 72.0 / 41.0 °C), `sms=true` refused. Must run before sauna-service publishes.
  - **The rain** (HAS-636, `rain started` / `rain over` / `room opening open rain` of smart-home-sdk 1.33.0, published by
    weather-service - HAS-638, HAS-639; epic HAS-630): **the one group told to the administrators alone** (owner
    2026-12-23). `HouseholdMessages.isRain` is the one rule, asked in four places, and **each of them is an exclusion
    nothing but a test holds**: `isTexted` (never texted), `WebPushHouseholdTransport.recipientsOf` (role `admin` and
    switched on, at home or not; none is nobody, never the members at home), `DiscordBotService.sendHouseholdMessage` (the
    technical channel, never the household one) and `PushPayload.pageOf` (`/weather` without an `acknowledgePath`). A new
    rain event left out of `isRain` would be texted and pushed to the household. **All watched openings closed is
    `openingsKnown` true without `devices`** - the SDK never writes an empty list; ask `openingsKnown` first, a missing one
    adds nothing. **An item of `devices` is `<registry name>: <room>`** (owner 2026-12-24: a list of windows without rooms
    says nothing), the room as `RoomName` spells it, ` (?)` after it for an unknown state, 50 characters at most (the SDK):
    `Cinema window left: cinema` is told as `okno lewe (kino)` (`openingInPolish`); an unknown room leaves the item as it
    comes. The registry names most sensors with their room in front - `openingName` leaves it out, in the titles too - and
    a new sensor of another name needs its Polish in `OPENING_NAMES`;
    the title of `room opening open rain` is the one of the cold (`openingTitle`). In `rain over` `openSince` is the start
    of the rain and `occurredAt` its last rise: the same minute leaves the time out. Tags `rain-<deviceId>` (the end
    replaces the start silently, `isQuiet`) and `rain-opening-<deviceId>`. Smoke test by the three event values,
    `sms=true` refused. Must run before weather-service publishes.
  - **Every transport is tried, all at once, and a failed one fails nothing else**
    (`HouseholdDispatcher`, `flatMap`): logged at ERROR with the transport named. At once and not
    in series: Discord retrying for over a minute must not hold back the SMS and the push. The
    message is acknowledged once all finished - handing it back would deliver it again by the
    transports that did succeed. A transport retries itself what another attempt can change: the
    Discord one with `DiscordDeliveryRetry`, the policy the alerts use (extracted for it). **Its
    warnings are logged under `DiscordDeliveryRetry` since HAS-274** (before:
    `NotificationMessageService`) - no dashboard of deployment-tools filtered by the old name.
  - **Who to reach is one package, `household.members`** (HAS-275): `HouseholdServicesConfig` (the
    WebClients of presence-service and database-service, `internal.service.*`, always there),
    `PresentMembersClient` (who is at home) and `HouseholdRegistryClient` (`GET /home/household`,
    read into a record of its own - name, phone, active, role as text - **never the
    `HouseholdMember` of the SDK**: a room or device enum this service does not know would fail the
    read of a phone). The push and the SMS take them from there.
  - **The SMS (HAS-275, package `household.sms`)** - what is easy to break:
    - **Only with `household.sms.enabled`** (`SmsConfig`): without it no SMS transport, no SMSAPI
      client, and the smoke test answers `sms=true` with 409. On in the shared document, off in
      `local` (`SMS_ENABLED=true`) and in `test` (SMSAPI at `http://localhost:1`). The start fails on
      a blank sender or token. The sender **`smart-home`** is the name registered at SMSAPI (active
      since 2026-10-24; the error 14 of that day came before it was confirmed).
    - **Recipients**: present by presence-service ∩ switched on with a phone in the registry,
      matched whatever the case; **cached 60 s** (`SmsRecipients`, `Mono.cache` with a TTL; a failed
      read is not kept). One SMS per member, one after the other; nobody at home completes, a failed
      read fails the transport - never an SMS to everybody instead; the transport fails only when no
      SMS was accepted.
    - **SMSAPI refuses with an error object, with a 4xx or with a 200** (`SmsApiClient`): accepted
      only with a 2xx, a `count` and no `error`. Logged at ERROR with the member and the **code
      alone** - the message may repeat the number; never the number, the text or the token. Nothing
      is retried (an SMS costs). The calls are excluded from Logbook (the form holds the phone).
    - **The text is the Discord sentence cut to 160 code points** (`SmsText`). Polish letters make
      it a Unicode SMS (70 characters a part): today's sentences fit one part; a longer one costs up
      to three per member (SMSAPI's `normalize=1` would be the way out, not taken).
    - **The Discord footer names who the SMS goes to** (`DiscordHouseholdTransport` asks the same
      cached `SmsRecipients`, within 5 s; a failure or a timeout leaves the footer as it was - the
      Discord message never waits for the SMS nor fails because of it). Without SMS no line.
    - **The smoke test `sms=true` texts the administrators** (`SmsSmoke`), at home or not - one SMS
      to the owner, never to every member.
    - The read of the registry is logged by Logbook at trace with its body (phones and MACs) - the
      accepted rule of the organization; database-service logs the same body.
  - **The Web Push (HAS-276, package `household.push`)** - what is easy to break:
    - **Only with `household.push.enabled`** (`WebPushConfig`, `@ConditionalOnBooleanProperty`):
      without it there is no push transport, no `WebClient` and no `internal.service` binding. On
      in the shared document, off in `local` (`PUSH_ENABLED=true` switches it on) and in `test`.
      With it on, the start fails on a missing or unreadable key, a public key of another pair
      (`VapidPair`: a signature of the private key checked with the public one - the JDK computes
      no public key) or a subject that is not `mailto:` / `https:` without quotes. The manifest
      needs `push-subject` besides the two VAPID variables.
    - **The JDK does all the cryptography** - no library: `WebPushEncryptor` (RFC 8291 /
      `aes128gcm`, one record, a new key pair and salt each message) is pinned by the test vector
      of RFC 8291 and by a decryption written apart in its test; `VapidSigner` signs ES256 in the
      P1363 form a JWT takes (`SHA256withECDSAinP1363Format`, not the DER of `SHA256withECDSA`),
      `aud` is the origin without user info or the default port, `k=` the public key re-encoded
      unpadded. The work runs on the parallel scheduler, off the event loop.
    - **Who gets it**: the members present by `presence-service`, 20 names a read of
      `database-service` (its bound), a name with a comma left out (the read splits on commas).
      Nobody at home completes; a failed read fails the transport and no push goes out - **never
      a push to everybody instead**. The transport fails only when there was a browser to reach
      and none took the message; the dispatcher then logs it at ERROR.
    - **Only the push services of `household.push.allowed-hosts`** (a host equal or below one, https
      only): the registry takes any https endpoint a browser gives, and this list is what keeps
      the service from posting anywhere else. A skipped subscription is logged by its host.
    - **404 / 410 removes the subscription** (`DELETE /home/push-subscriptions?endpoint=` of
      `database-service` >= 0.19.0); a removal that fails is a WARN, and the next message that finds
      it tries again. Any other answer - 429 and 5xx included - fails that browser for this
      message; nothing is retried (the next reminder is the next attempt, Discord has the message).
    - **The payload is the shape the service worker of Angular shows by itself**
      (`{"notification": {...}}`, `data.onActionClick.default`) - the application (HAS-284) needs
      no worker of its own; the Jira text named `{title, body, path, tag}`, which are all inside.
      `tag` is `appliance-<deviceId>` - **no `Topic` header**: Apple answered our `appliance-133` with
      400 `BadWebPushTopic` on the first real push (0.6.1 logs the reason of a refusal, which showed it);
      the tag still replaces the notification on the phone. `renotify` is off for the acknowledgement, which
      replaces the notification without a sound. `requireInteraction` (owner, 2026-10-26: a Chrome banner
      went after a few seconds) keeps it on the screen until clicked or closed - off for the acknowledgement,
      ignored by iOS; whether Chrome on Windows honours it is checked on the first push after the release.
    - **A subscription is never logged**: the endpoint is an address anybody could post to that
      browser with. The calls to the push services are kept out of Logbook by
      `logbook.client.predicate.exclude` (a glob on the whole URL) - **a new allowed host needs its
      line there too**. The read and the removal of `database-service` are logged at trace with the
      rest (the accepted rule of the organization).
    - **Logged as "delivered by [push]" also when nobody was at home** - the transport completed;
      the INFO line before it says that nobody was.
  - **`GET /skippy?category=household` posts to Discord only**, through `DiscordBotService`
    directly - a smoke test must not send an SMS or wake a phone. A mapping of its own
    (`params = "category=household"`, the value as written): the alert call neither reads nor
    checks the household parameters.
- **The SMS of the household requests** (HAS-410, epic HAS-407, `database-service` >= 0.22.0) - what is easy
  to break:
  - **The first `@Scheduled` task**: `SchedulingConfig` (`@EnableScheduling` under `@Profile("!test")` - a
    context test schedules nothing) and `RequestsSmsSchedule`, only with `household.requests.enabled` (on in
    the shared document, off in `local` and `test`), cron `household.requests.send-at` **in
    `household.requests.zone`** - the pod runs in UTC, so without the zone 08:00 would be 09:00 or 10:00 of the
    house (`RequestsScheduleTest` pins 07:00 UTC on the day the clocks go back). Bounded at 2 min.
  - **`RequestsSmsPass` never fails** and texts **every recipient, at home or not** (the owner's decision),
    one after the other: the pending requests (`PendingRequestsClient`, read into `MemberRequest` of the SDK -
    no enum in it), the phones from `HouseholdRegistryClient` (matched whatever the case). A recipient not
    in the registry, switched off or without a phone is a WARN and stays pending.
  - **Only the ids of an accepted SMS are marked sent, at once after that SMS** (a `PUT` per recipient, not
    one at the end as the task said - the review of HAS-410: the bound of 2 min could cut a pass between the
    SMS and the marking, and they would go out again); a marking that fails is an ERROR with the ids, and the
    next morning repeats that SMS once (accepted: an SMS twice beats one never). An accepted SMS counts in
    the outcome whatever its marking.
  - **One pass at a time** (`running`, an `AtomicBoolean`): the manual trigger during the 08:00 pass, or the
    other way round, does nothing - both would read the same pending requests and text everybody twice.
  - **The words** (`RequestsSmsText`, written out in its test; the owner's call on a real SMS): not cut to
    160 like `SmsText` - kept whole up to 201 code points (3 Unicode parts), the rest `i jeszcze N`, only
    what the text carries marked. The text is never logged.
  - **`POST /requests/send`** runs the same pass by hand (not routed, next to `/skippy`): it texts every
    member with a pending request - the check after a deploy, not a smoke test.
  - `SmsApiClient` is public since HAS-410 (the pass lives in another package); nothing else of it changed.
- **The reminders and the announcements of the requests** (HAS-416, epic HAS-407, `database-service` >= 0.24.0,
  owner 2026-11-10) - what is easy to break:
  - **Two passes in `RequestsReminders`, each one at a time**: `announceDone` every
    `household.requests.announce-every` (the requests ticked off, one message per author) and `evening` at
    `household.requests.remind-at` in the zone of the house (the reminders of the open texted requests not
    reminded since 00:00 of the house, then the requests open `stale-after` after their SMS to their authors).
    Scheduled in `RequestsSmsSchedule` with the morning SMS, each bounded at 2 min - **never below a push (15 s)
    or an SMS (20 s)**: a bound that cuts a pass between a delivered message and its marking tells it again (the
    review of HAS-416 caught 9 s); a fixed delay starts the next pass after this one completed, so they never
    overlap anyway. **The delays carry their units in `application.yaml`**
    (`60s`, `3d`): `@Scheduled` reads `fixedDelayString` itself, and a bare `60` there is 60 ms whatever
    `@DurationUnit` binds - `RequestsScheduleTest` asks the scheduler for the interval.
  - **`RequestsProperties` is bound by `RequestsConfig`**, not by the schedule since HAS-416: the manual
    triggers read the zone and `stale-after` with the schedule off; `requestsClock` is the clock of the house.
  - **A message for one member is `MemberMessenger`** (package `household` since HAS-626, with a second mode, below): `PersonalPush` (package `household.push`, only with the
    push on) to every browser that member subscribed, **at home or not** - the household transport asks
    presence-service, this does not; an SMS only when no browser took it (none, or all failed) and the member
    has a phone (owner: Web Push, the SMS in reserve). `UNREACHABLE` (no browser, no phone) is what no later
    attempt changes - the announcements to such an author are marked with a WARN, or they come back every
    minute; `FAILED` (a push failed without a phone, an SMS refused, the SMS switched off) is not marked and goes
    again - an SMSAPI that keeps refusing is an ERROR a minute until it is fixed.
  - **Only what a delivered message carried is marked**, at once after it; a marking that fails is an ERROR with
    the ids and that message goes again. The reads come from database-service already in the order of their
    addressees and are grouped whatever the case of a name.
  - **The words** (`RequestsReminderText`, written out in its test; the owner's call on a real message): the
    lists of the morning SMS (`RequestsSmsText.fit`, shared - 201 code points, `i jeszcze N`), the person in
    brackets so no name is declined and no verb takes a gender. Each kind has its own push tag
    (`requests-done`, `-reminder`, `-stale`), opens My room (`/room`); the reminder stays on the screen.
  - **A request written for oneself is never told to its author as still open** (it is reminded every evening):
    it is marked `stale-announced` without a word.
  - **`/requests/remind` by day reminds everybody for that day**: the evening pass then finds them reminded
    since 00:00 and reminds nobody - a check after a deploy is best run in the evening, or not at all.
  - **`AllowedEndpoints`** holds the check of `household.push.allowed-hosts` for both push paths since HAS-416.
  - `POST /requests/announce` and `/requests/remind` run the passes by hand (not routed) - they tell real people.
- **The reminders of the waste collections** (HAS-626, epic HAS-622, `database-service` >= 0.31.0, owner 2026-12-22) -
  what is easy to break:
  - **When a reminder is due is `WasteReminder` alone**, pure and pinned by its test: advance two days before; for a day
    of bulky waste or textiles **alone** the latest Saturday at least two days before; evening the day before. Any other
    fraction on the day makes it a regular one. Each only inside its window (both ends included), never once marked;
    the evening one never once `putOutAt` is set. No reminder on the morning of the collection, no repeat - the
    owner's decision, not a gap.
  - **The end of the range of `database-service` is not included** - today + 14 days is asked for as today + 15.
  - **Sent once is `told` and the mark together** (`WasteReminders`): a reminder at least one recipient took is
    remembered in the memory at that moment, and forgotten when `database-service` has marked it. A marking that fails, or
    a pass cut off before it, is then only marked by the next pass. Without it a `database-service` that answers the reads
    and refuses the marks would text everybody every 5 min until the cut-off. A restart in between may send it once more
    (accepted). All recipients at once, a failed one is an ERROR and not retried; one nobody took goes again.
  - **`MemberMessenger.deliverByBoth`** is a push and an SMS at the same time (every evening reminder, the advance one of a
    special day); `deliver` stays the push with the SMS in reserve. The SMS is never retried.
  - **`WasteSchedule`**: `check-every` carries its unit in `application.yaml` (`@Scheduled` reads it itself), the times are
    **quoted** (an unquoted `19:00` is a number of YAML); the first pass waits one delay, so a rollout never has two pods
    sending; bounded at 4 min - never below a push (15 s) plus an SMS (20 s). A window shorter than `check-every` is
    refused at the start: a reminder could fall between two passes.
  - **The words** (`WasteReminderText`, written out in its test; the owner's call on a real message): never cut - the test
    goes through every set of fractions against 201 code points, so a longer sentence fails there. A fraction added to
    the SDK stops the compiler; one stored before this service knows it fails the read of the schedule (an ERROR a pass),
    so this service moves to the SDK first.
  - **`WasteScheduleCheck`** warns on the technical channel, in English, on 1 and 15 December while the next year has no
    collection; a read that failed is an ERROR, never "missing".
  - `POST /waste/remind` runs the pass by hand (not routed): only what is due then, but to real people.
- **Surefire activates the `test` profile for every class**; that document excludes
  `RabbitAutoConfiguration`, so no test needs a broker, and switches the console logs back to
  plain text. `RabbitConnectionNameTest` puts the auto-configuration back for its own contexts
  (`spring.autoconfigure.exclude=`), because the connection factory is its subject, and keeps
  the listener containers from starting (`spring.rabbitmq.listener.simple.auto-startup=false`,
  a broker address nothing listens on) — a context test that needs the factory copies both.
