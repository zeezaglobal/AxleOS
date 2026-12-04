# AxleOS

This is a Kotlin Multiplatform project targeting Android, iOS, Web and a Ktor server.

| App | Who uses it | Sign-in |
|---|---|---|
| Customer app, Android and iOS ([sharedUI](./sharedUI/src/commonMain/kotlin)) | Customers: their vehicles, the mechanic's videos, quotes to accept | Mobile number + SMS code |
| Mechanic app, Android ([mechanicApp](./mechanicApp/src/main/kotlin)) | Mechanics: their jobs, videos for the customer, quotes | Email + password |
| Web ([webApp](./webApp/src)) | Workshop staff: a different dashboard per role. Also the customer link page `/v/{link}` | Email + password |

Web dashboards by role ([webApp/src/dashboards](./webApp/src/dashboards)):

| Role | Dashboard |
|---|---|
| Super Admin | Platform: every workshop with its numbers; add workshops and their owners; all users |
| Branch Owner | Business: growth across their branches, per-branch breakdown, team, customers, vehicles |
| Branch Manager | Today: today's and this week's work at their branch, team by role, walk-ins |
| Front Desk | Reception: one search for mobile, name or plate; one-step walk-in check-in |
| Mechanic | Workshop floor: vehicle lookup by number plate (read-only) |
| Staff | Lookup: customers and vehicles (read-only) |

* [/server](./server/src/main/kotlin) is a Ktor server (Netty, port 8080). It depends on
  [sharedLogic](./sharedLogic), which has a JVM target for it.

* [/iosApp](./iosApp/iosApp) contains an iOS application. Even if you’re sharing your UI with Compose Multiplatform,
  you need this entry point for your iOS app. This is also where you should add SwiftUI code for your project.

* [/sharedLogic](./sharedLogic/src) is for the code that will be shared between app targets in the project.
  The most important subfolder is [commonMain](./sharedLogic/src/commonMain/kotlin). If preferred, you
  can add code to the platform-specific folders here too.

* [/sharedUI](./sharedUI/src) is for code that will be shared across your Compose Multiplatform applications.
  It contains several subfolders:
  - [commonMain](./sharedUI/src/commonMain/kotlin) is for code that’s common for all targets.
  - Other folders are for Kotlin code that will be compiled for only the platform indicated in the folder name.
    For example, if you want to use Apple’s CoreCrypto for the iOS part of your Kotlin app,
    the [iosMain](./sharedUI/src/iosMain/kotlin) folder would be the right place for such calls.
    Similarly, if you want to edit the Desktop (JVM) specific part, the [jvmMain](./sharedUI/src/jvmMain/kotlin)
    folder is the appropriate location.

* [/webApp](./webApp) contains a React web application. It uses the Kotlin/JS library produced
  by the [sharedLogic](./sharedLogic) module.

### Running the apps

Use the run configurations provided by the run widget in your IDE's toolbar. You can also use these commands and options:

- Server: `./gradlew :server:run`, then open http://localhost:8080
- Android app: `./gradlew :androidApp:assembleDebug`
- Web app:
  1. Install [Node.js](https://nodejs.org/en/download) 20.19+ or 22.12+ (which includes `npm`)
  2. Build and run the web application:
     ```shell
     npm run build:shared
     npm install
     npm run start
     ```
  3. Open http://localhost:5173
- iOS app (needs a Mac): open the [/iosApp](./iosApp) directory in Xcode and run it. Xcode builds the
  `SharedUI` framework from Gradle. The Simulator reaches the server at `localhost`; for a real iPhone, set
  `SERVER_URL` in [MainViewController.kt](./sharedUI/src/iosMain/kotlin/com/zeezaglobal/axleos/MainViewController.kt)
  to your Mac's Wi-Fi address.
- Android app on a phone: run `adb reverse tcp:8080 tcp:8080` so the phone reaches the server at `localhost`.
- Customer sign-in codes: without MSG91 settings (see [SMS](#sms-msg91)), codes are written to the
  server log instead of being texted.

### Authentication and roles

The server uses JWT access tokens (15 minutes) and refresh tokens (30 days, single use).
Roles, permissions and request/response models are in
[sharedLogic](./sharedLogic/src/commonMain/kotlin/com/zeezaglobal/axleos) so the apps can use them too.

| Role | Can manage | Branches |
|---|---|---|
| Super Admin | everyone, all branches; creates branches | none (global) |
| Branch Owner | managers, staff, mechanics, front desk; edits own branches | one or more |
| Branch Manager | staff, mechanics, front desk | exactly one |
| Staff, Mechanic, Front Desk | nobody | exactly one |

Customers and vehicles belong to a branch. Owners, managers and front desk can add them;
staff and mechanics can only look them up. Mechanics, front desk, managers and owners can move a
vehicle through its visit (checked in, inspection, in service, ready for pickup...); owners, managers
and super admins can send announcements to their customers.

On first start, with no users in the database, the server creates a super admin.
Set these environment variables for anything beyond local development:

| Variable | Default |
|---|---|
| `JWT_SECRET` | random per start (tokens stop working after a restart) |
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | H2 file database in `server/data/` |
| `SUPERADMIN_EMAIL` | `admin@axleos.local` |
| `SUPERADMIN_PASSWORD` | generated and printed in the log once |
| `FIREBASE_CREDENTIALS` | path to a Firebase service-account JSON; without it pushes are only logged |
| `MSG91_AUTH_KEY`, `MSG91_OTP_TEMPLATE_ID` | unset: texts are only logged. Both set: codes are texted through MSG91 (see [SMS](#sms-msg91)) |
| `MSG91_JOB_TEMPLATE_ID` | unset: job-update texts are only logged (push and inbox still work) |
| `MSG91_SHORT_URL` | on; `false` sends job links unshortened |
| `SMS_TO_EMULATOR` | off; `true` also delivers every SMS (codes, job links) to running Android emulators via adb (`ADB_PATH` if adb isn't in the Android SDK) |

Endpoints: `POST /auth/register`, `/auth/login`, `/auth/refresh`, `/auth/logout`, `/auth/change-password`,
`GET /auth/me`, `/users` (GET, POST, `GET/PATCH /users/{id}`, `POST /users/{id}/reset-password`),
`/branches` (GET, POST, `GET/PATCH /branches/{id}`), `/customers` (GET `?branchId=`, POST,
`GET /customers/{id}`) and `/vehicles` (GET `?branchId=` or `?customerId=`, POST, `GET /vehicles/{id}`).
All except register, login, refresh and logout need `Authorization: Bearer <accessToken>`.

### SMS (MSG91)

The server texts customers their sign-in code (customer app and the job link page) and job
updates with their link. In production it sends them through [MSG91](https://msg91.com)'s Flow API
([Msg91SmsSender](./server/src/main/kotlin/com/zeezaglobal/axleos/customerapp/Msg91SmsSender.kt)).
Texts to Indian numbers only deliver on DLT-approved templates, so set up DLT first:

1. Register on a DLT portal (Jio, Airtel, Vodafone Idea, ...) as a business: your entity, a 6-letter
   sender ID (header, e.g. `AXLEOS`) and two templates. Variables are `{#var#}` there:
   - Sign-in code (Service Implicit): `Your AxleOS code is {#var#}. It expires in {#var#} minutes. Don't share it.`
   - Job update (Service Explicit or Implicit): `AxleOS: {#var#}. Details: {#var#}`
2. In MSG91, add the sender ID and your DLT entity ID, then create the two templates with the same
   text and the DLT template IDs. Use these variable names, which the server fills in:
   - Sign-in code: `##otp##` and `##minutes##`
   - Job update: `##title##` (cut to 30 characters) and `##link##` (MSG91 shortens it unless
     `MSG91_SHORT_URL=false`; whitelist the short-link domain in DLT if your operator asks)
3. Set `MSG91_AUTH_KEY` (MSG91 → API → Auth key), `MSG91_OTP_TEMPLATE_ID` and
   `MSG91_JOB_TEMPLATE_ID` (MSG91 template IDs) and restart the server.

If a sign-in code can't be sent, the customer sees "We couldn't send the code" and can ask again
right away; MSG91's reason is in the server log.

### Push notifications

The customer app gets a push (Firebase Cloud Messaging) when staff change a vehicle's status
(`PATCH /vehicles/{id}/status`) or send an announcement (`POST /notifications/announcements`).
Every notification is also saved to the customer's in-app inbox (the bell), so nothing is lost
when push is off. The app registers its token after sign-in (`POST /customer/devices`) and removes
it on sign-out.

Everything builds and runs without Firebase. To turn pushes on:

1. Create a Firebase project and add an Android app with package `com.zeezaglobal.axleos`.
   Put its `google-services.json` in [androidApp/](./androidApp). The build applies the
   Google Services plugin only when that file exists.
2. In Firebase, go to Project settings → Service accounts → Generate new private key. Keep the
   JSON out of git and start the server with `FIREBASE_CREDENTIALS=/path/to/key.json`.
3. iOS (on a Mac):
   - In Xcode, add the package `https://github.com/firebase/firebase-ios-sdk` with the
     FirebaseMessaging product.
   - Add an iOS app in Firebase with your bundle id and drag its `GoogleService-Info.plist` into
     the iosApp target.
   - Enable the Push Notifications capability and the Remote notifications background mode.
   - Upload an APNs auth key under Firebase → Cloud Messaging.
   - [iOSApp.swift](./iosApp/iosApp/iOSApp.swift) only turns on push when the Firebase package and
     the plist are both present.

Android channels: "Vehicle updates" (high priority) and "Workshop announcements", so customers can
mute offers but keep status updates.

### Service jobs: mechanic videos and quotes

1. Front desk, a manager or the owner clicks **Assign** on a vehicle (web) and picks a mechanic.
   The mechanic gets a push in the mechanic app.
2. The mechanic records a short introduction video and sends it. The customer gets an SMS and a push
   with a link to `PUBLIC_WEB_URL/v/{link}`, and sees the job in the customer app.
3. The mechanic inspects the car, records what they found, and sends a quote (line items in ₹).
4. The customer accepts or asks for changes, in the app or on the link page. The link page asks for
   an SMS code first, so a forwarded link can't approve work. On changes, the mechanic sends a new quote.
5. The mechanic records the finished work and sends it. The job closes and the vehicle shows
   "Ready for pickup".

Videos are recorded with the phone's camera app (up to 2 minutes) and uploaded to the server.
They're stored in `MEDIA_DIR` (default `server/data/media`), up to 300 MB each.

| Variable | Default |
|---|---|
| `PUBLIC_WEB_URL` | `http://localhost:5173`: the address in links texted to customers |
| `MEDIA_DIR` | `./data/media` |

On a phone over USB or wireless debugging, forward both ports so links and videos open:
`adb reverse tcp:8080 tcp:8080` and `adb reverse tcp:5173 tcp:5173`.

For mechanic-app pushes, add an Android app with package `com.zeezaglobal.axleos.mechanic` to the
same Firebase project and put its `google-services.json` in [mechanicApp/](./mechanicApp).

### Running tests

Use the run button in your IDE's editor gutter, or run tests using Gradle tasks:

- Server tests: `./gradlew :server:test`
- Android tests: `./gradlew :sharedUI:testAndroidHostTest :sharedLogic:testAndroidHostTest`
- Web tests: `./gradlew :sharedLogic:jsTest`
- iOS tests: `./gradlew :sharedLogic:iosSimulatorArm64Test`

---

Learn more about [Kotlin Multiplatform](https://www.jetbrains.com/help/kotlin-multiplatform-dev/get-started.html)…
