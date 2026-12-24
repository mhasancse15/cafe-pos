# Cafe POS

An offline-first point of sale: item rules, a pricing engine, cash / card / split payments, upload
with WorkManager, and a daily summary. Kotlin, Compose, Room, Hilt, Coroutines + Flow. minSdk 24.

Read [DECISIONS.md](DECISIONS.md) for the design choices and [ANSWERS.md](ANSWERS.md) for the numbers.

## Setup

- JDK 17 or newer and Android SDK 36.
- `./gradlew test` runs every test. The first run downloads the Robolectric Android jars.
- `./gradlew :app:installDebug` installs the app. A ready APK is in [`apk/`](apk).

## Architecture

| Module | Contents |
|---|---|
| `:domain` | Pure Kotlin: catalog model, `validate`, `priceOrder`, `TrustedClock`. No Android. |
| `:backend` | Pure Kotlin: the `PosApi` contract, `FakePosApi`, and its JSON data |
| `:app` | Room, payments, sync, Hilt and the Compose UI |

Inside `:app`:

- `data`: Room and the repositories. Every order or payment change is a transaction in `OrderRepository`.
- `payment`: `CardGateway` turns the Java callback SDK into suspend functions. `PaymentCoordinator`
  runs charges in an application scope and recovers interrupted ones at start.
- `sync`: `SyncEngine` holds the upload logic; `SyncWorker` only calls it.
- `platform`: uptime clock, network state, small preference stores.
- `ui`: MVVM. ViewModels expose `StateFlow`; screens show what is in Room.
  `Theme.kt` and `Components.kt` hold the design system (white theme only). The tabs are Sell
  (Menu / Cart), Orders, Summary and Test hooks.
- `di/AppModule.kt`: all Hilt bindings.

**Changing the catalog:** edit `backend/src/main/resources/fakeapi/catalog_v1.json`. No code change is
needed for new products, sizes, groups, rules, percentages or happy hour times. A new *kind* of
promotion needs a new `Promotion` type. The app picks up a changed file at its next start.

## Trying the acceptance tests by hand

The **Test hooks** tab sets the server time, forces failures, turns the network off and switches to
catalog version 2. For example, set `2026-11-20T15:30:00` for TC-06.

- TC-15: choose `HANG_AFTER_SAVE`, make a sale, force-stop the app within 30 seconds, open it again.
- The failure mode and "No network" go back to normal when the app restarts. The server's orders,
  clock and catalog version are kept.

| Cases | Test class |
|---|---|
| TC-01 to TC-04 | `ValidationTest` |
| TC-05 to TC-08 | `PricingTest` |
| TC-09, TC-10, TC-17 | `PaymentTest` |
| TC-11 to TC-13 | `TerminalCasesTest` |
| TC-14 to TC-16, TC-18 | `SyncTest` |

## Trade-offs and limits

- **Killing the app during a charge.** The simulated terminal keeps its memory in our process, so
  after a real kill it answers NOT_FOUND even though it took the money. The app never charges
  again; it asks the cashier to read the terminal slip. A terminal that remembers the ref is
  settled automatically, which is what the TC-17 test does.
- **Offline after a reboot** the server time is an estimate and can run behind (D1). It is flagged
  on screen and on the order.
- **Server time can be up to one response's delay behind**, because it is taken when the response
  arrives.
- **The fake server's clock** starts from the phone's clock at first start and after a reboot. This is
  the only place the app reads it.
- **The fake server saves its state** in its own preferences file. Without that, TC-15 could not be
  shown with a real kill.
- **No refunds**, because the terminal SDK has none. An order with an approved card part must be
  completed.
- One open order at a time, and one till (`T1`).
- The first start needs the server once, to get the menu and the time.

## Unfinished

- No Compose UI tests; the screens were checked by hand on an emulator.
- No receipt printing. The receipt is shown on screen.

Bonus: the order board uses the fake WebSocket feed (`OrderEvents`), GitHub Actions runs the tests on
every push, and the engine is in a pure Kotlin module.

## Hours spent

TODO: fill in the actual hours.
