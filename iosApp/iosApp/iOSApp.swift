import SwiftUI

@main
struct iOSApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) var appDelegate

    var body: some Scene {
        WindowGroup {
            ContentView()
        }
    }
}

#if canImport(FirebaseMessaging)
import FirebaseCore
import FirebaseMessaging
import UserNotifications

/**
 * Push notifications through Firebase Cloud Messaging. Builds without the Firebase package
 * skip all of this and the app runs without push (see README, "Push notifications").
 *
 * The shared Kotlin code (IosPushClient) asks for permission after sign-in and reads the
 * token saved here, so the keys below must match it.
 */
class AppDelegate: NSObject, UIApplicationDelegate, MessagingDelegate, UNUserNotificationCenterDelegate {
    private let tokenKey = "axleos.fcmToken"

    func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil
    ) -> Bool {
        guard Bundle.main.path(forResource: "GoogleService-Info", ofType: "plist") != nil else {
            print("AxleOS: push off, GoogleService-Info.plist isn't in the app")
            UserDefaults.standard.set(false, forKey: "axleos.pushEnabled")
            return true
        }
        FirebaseApp.configure()
        Messaging.messaging().delegate = self
        UNUserNotificationCenter.current().delegate = self
        UserDefaults.standard.set(true, forKey: "axleos.pushEnabled")
        // Already allowed on an earlier launch: register straight away so the token stays fresh.
        UNUserNotificationCenter.current().getNotificationSettings { settings in
            if settings.authorizationStatus == .authorized {
                DispatchQueue.main.async { application.registerForRemoteNotifications() }
            }
        }
        return true
    }

    func application(_ application: UIApplication, didRegisterForRemoteNotificationsWithDeviceToken deviceToken: Data) {
        Messaging.messaging().apnsToken = deviceToken
    }

    func messaging(_ messaging: Messaging, didReceiveRegistrationToken fcmToken: String?) {
        UserDefaults.standard.set(fcmToken, forKey: tokenKey)
    }

    /** Shows the banner even while the app is open, and lets the screen refresh. */
    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        willPresent notification: UNNotification,
        withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void
    ) {
        NotificationCenter.default.post(name: Notification.Name("AxleOSPushReceived"), object: nil)
        completionHandler([.banner, .list, .sound])
    }
}
#else
class AppDelegate: NSObject, UIApplicationDelegate {}
#endif
