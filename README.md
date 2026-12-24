# Cafe POS

An offline-first point of sale: item rules, a pricing engine, cash / card / split payments, upload
with WorkManager, and a daily summary. Kotlin, Compose, Room, Hilt, Coroutines + Flow. minSdk 24.

Read [DECISIONS.md](DECISIONS.md) for the design choices and [ANSWERS.md](ANSWERS.md) for the numbers.

## Setup

- JDK 17 or newer and Android SDK 36.
- `./gradlew test` runs every test. The first run downloads the Robolectric Android jars.
- `./gradlew :app:installDebug` installs the app.
- **[Download the debug APK](https://github.com/mhasancse15/cafe-pos/raw/main/apk/cafe-pos-debug.apk)**
  (12 MB, Android 7.0 or newer).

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
