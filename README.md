# AxleOS

This is a Kotlin Multiplatform project targeting Android, iOS, Web and a Ktor server.

| App | Who uses it | Sign-in |
|---|---|---|
| Customer app, Android and iOS ([sharedUI](./sharedUI/src/commonMain/kotlin)) | Customers: their vehicles, the mechanic's videos, quotes to accept | Email and password, Google, or mobile number + code (Firebase Phone Auth on Android) |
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
- Customer accounts: customers sign in with email and password (confirmed with an emailed code), with
  Google, or with their mobile number. They see every vehicle a workshop recorded under that email or
  number. Without `SMTP_HOST`, emails and their codes are written to the server log instead of being sent.
- Google sign-in on Android: create an OAuth *Web* client in Google Cloud (plus an Android client for the
  app's package and signing key), put the web client id in `local.properties` as
  `googleWebClientId=...` and in the server's `GOOGLE_CLIENT_IDS`. Without it the Google button is hidden.
- Mobile-number codes: the Android app uses Firebase Phone Auth (see
  [Customer sign-in](#customer-sign-in-firebase-phone-auth)); Firebase's test numbers work there.
  iOS asks the server instead, which sends the code on WhatsApp (see
  [WhatsApp](#whatsapp-meta-cloud-api)) or by SMS, and without either writes it to the server log.
- Quote codes and job updates go by email when the workshop has the customer's email, otherwise by
  WhatsApp or SMS to their number. Push and the in-app inbox reach them either way.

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
| `FIREBASE_CREDENTIALS` | path to a Firebase service-account JSON; without it pushes are only logged and the Android app's Firebase sign-in is refused |
| `SMTP_HOST`, `SMTP_PORT`, `SMTP_USER`, `SMTP_PASSWORD`, `EMAIL_FROM` | unset: customer emails (codes, job links) are only logged. Port defaults to 587 with STARTTLS |
| `GOOGLE_CLIENT_IDS` | unset: Google sign-in is off. Comma-separated OAuth client ids (on Android, the web client id) |
| `MSG91_AUTH_KEY`, `MSG91_OTP_TEMPLATE_ID` | unset: texts are only logged. Both set: codes are texted through MSG91 (see [SMS](#sms-msg91)) |
| `MSG91_JOB_TEMPLATE_ID` | unset: job-update texts are only logged (push and inbox still work) |
| `MSG91_SHORT_URL` | on; `false` sends job links unshortened |
| `WHATSAPP_ACCESS_TOKEN`, `WHATSAPP_PHONE_NUMBER_ID` | unset: no WhatsApp. Set: messages with a template go on WhatsApp through Meta's Cloud API (see [WhatsApp](#whatsapp-meta-cloud-api)) |
| `WHATSAPP_OTP_TEMPLATE`, `WHATSAPP_JOB_TEMPLATE` | the Authentication template for sign-in codes and the Utility template for job updates; at least one |
| `WHATSAPP_LANGUAGE`, `WHATSAPP_API_VERSION` | `en`, `v23.0`; the templates' language code and the Graph API version |
| `SMS_TO_EMULATOR` | off; `true` also delivers every SMS (codes, job links) to running Android emulators via adb (`ADB_PATH` if adb isn't in the Android SDK) |

Endpoints: `POST /auth/register`, `/auth/login`, `/auth/refresh`, `/auth/logout`, `/auth/change-password`,
`GET /auth/me`, `/users` (GET, POST, `GET/PATCH /users/{id}`, `POST /users/{id}/reset-password`),
`/branches` (GET, POST, `GET/PATCH /branches/{id}`), `/customers` (GET `?branchId=`, POST,
`GET/PATCH /customers/{id}`) and `/vehicles` (GET `?branchId=` or `?customerId=`, POST, `GET /vehicles/{id}`).
All except register, login, refresh and logout need `Authorization: Bearer <accessToken>`.

### Customer sign-in (Firebase Phone Auth)

The Android customer app signs in with [Firebase Phone Auth](https://firebase.google.com/docs/auth/android/phone-auth):
Google texts the code and checks it (it handles India's DLT rules itself), then the app sends the
Firebase ID token to `POST /customer-auth/firebase`. The server checks the token with the same
service-account key as push (`FIREBASE_CREDENTIALS`), takes the verified number from it and issues
the usual AxleOS tokens. Android can also read the SMS itself and sign in without typing the code.
([FirebasePhoneVerifier](./androidApp/src/main/kotlin/com/zeezaglobal/axleos/auth/FirebasePhoneVerifier.kt),
[PhoneTokenVerifier](./server/src/main/kotlin/com/zeezaglobal/axleos/customerapp/PhoneTokenVerifier.kt))

Setup in the [Firebase console](https://console.firebase.google.com) for the project:

1. Authentication → Sign-in method → enable **Phone**. Phone sign-in needs the Blaze
   (pay-as-you-go) plan; Google bills each SMS.
2. Project settings → the customer app (`com.zeezaglobal.axleos`) → add the **SHA-1 and SHA-256**
   of every key the app is signed with (debug and release; Play App Signing's too).
3. If the Android API key is restricted (Google Cloud → Credentials), add **Identity Toolkit API**
   and **Token Service API** to its allowed APIs.
4. Optional: Authentication → Sign-in method → Phone → test numbers with fixed codes, for testing
   without real texts.

Firebase Phone Auth covers sign-in in the Android app only. The iOS app and the job link page
(accepting a quote in the browser) get their codes from the server, and job updates are sent by
the server, on WhatsApp (see [WhatsApp](#whatsapp-meta-cloud-api)) or by SMS, besides push and
the in-app inbox.

### WhatsApp (Meta Cloud API)

The server can send customers their sign-in codes (iOS app and the job link page) and job updates
(the mechanic's introduction video, quotes, the customer's link) on WhatsApp, directly through
Meta's [WhatsApp Cloud API](https://developers.facebook.com/docs/whatsapp/cloud-api)
([WhatsAppSender](./server/src/main/kotlin/com/zeezaglobal/axleos/customerapp/WhatsAppSender.kt)).
Each kind needs its own template; a kind without one goes by SMS. If Meta refuses a message it
goes by SMS instead when MSG91 SMS is set up; otherwise a sign-in code shows "We couldn't send the
code" and a job update is only logged. A number without WhatsApp is accepted and fails later
(WhatsApp Manager shows it). Push and the in-app inbox get every job update anyway.

1. In [Meta for Developers](https://developers.facebook.com/apps), create an app (type Business)
   linked to your Business portfolio and add the **WhatsApp** product. Complete business
   verification in Business Settings.
2. WhatsApp → API Setup: add your business phone number (one not used on the WhatsApp app) and
   note its **Phone number ID** (an ID, not the number).
3. In [WhatsApp Manager](https://business.facebook.com/wa/manage/message-templates/) create the
   templates, language English, and wait for approval:
   - Sign-in code: category **Authentication**, e.g. `axleos_login_code`, with the **Copy code**
     button. Meta writes the text; the server fills in the code.
   - Job update: category **Utility**, e.g. `axleos_job_update`, body `{{1}}` + new line + `{{2}}`.
     The server fills in the title, then the message with the link, e.g. `{{1}}` = "Quote for
     KL07AB1234: ₹3,300.00", `{{2}}` = "Ravi inspected your Swift. Approve: https://…".
4. Business Settings → Users → System users: add a system user, give it the app and the WhatsApp
   account, and generate a token (no expiry) with `whatsapp_business_messaging` and
   `whatsapp_business_management`. The temporary token on API Setup expires in 24 hours.
5. Set `WHATSAPP_ACCESS_TOKEN`, `WHATSAPP_PHONE_NUMBER_ID`, `WHATSAPP_OTP_TEMPLATE` and
   `WHATSAPP_JOB_TEMPLATE` (plus `WHATSAPP_LANGUAGE` if the templates aren't `en`, e.g. `en_US`)
   and restart the server.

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
2. The mechanic records a short introduction video and sends it. The customer gets an email (or, without one, a WhatsApp message or SMS) and a push
   with a link to `PUBLIC_WEB_URL/v/{link}`, and sees the job in the customer app.
3. The mechanic inspects the car, records what they found, and sends a quote (line items in ₹).
4. The customer accepts or asks for changes, in the app or on the link page. The link page asks for
   a code (emailed, or texted without an email) first, so a forwarded link can't approve work. On changes, the mechanic sends a new quote.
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
