package com.zeezaglobal.axleos.api

import com.zeezaglobal.axleos.auth.Permission
import com.zeezaglobal.axleos.auth.Role
import kotlinx.serialization.Serializable

// ---- Auth ----

@Serializable
data class LoginRequest(val email: String, val password: String)

/**
 * Signs up a new workshop: creates its first branch and a Branch Owner account.
 * Other roles are added later by the owner or manager, not through sign-up.
 */
@Serializable
data class RegisterRequest(
    val name: String,
    val email: String,
    val password: String,
    val branchName: String,
    val branchAddress: String = "",
)

@Serializable
data class RefreshRequest(val refreshToken: String)

@Serializable
data class LogoutRequest(val refreshToken: String)

@Serializable
data class ChangePasswordRequest(val currentPassword: String, val newPassword: String)

@Serializable
data class TokenResponse(
    val accessToken: String,
    val refreshToken: String,
    /** Seconds until [accessToken] expires. */
    val expiresIn: Long,
    val tokenType: String = "Bearer",
    val user: UserDto,
)

// ---- Users ----

@Serializable
data class UserDto(
    val id: String,
    val email: String,
    val name: String,
    val role: Role,
    val branchIds: List<String>,
    val active: Boolean,
    val permissions: Set<Permission> = role.permissions,
)

@Serializable
data class CreateUserRequest(
    val email: String,
    val name: String,
    val password: String,
    val role: Role,
    val branchIds: List<String> = emptyList(),
)

/** Only the fields that are set are changed. */
@Serializable
data class UpdateUserRequest(
    val name: String? = null,
    val role: Role? = null,
    val branchIds: List<String>? = null,
    val active: Boolean? = null,
)

@Serializable
data class ResetPasswordRequest(val newPassword: String)

// ---- Branches ----

@Serializable
data class BranchDto(
    val id: String,
    val name: String,
    val address: String,
)

@Serializable
data class CreateBranchRequest(val name: String, val address: String = "")

@Serializable
data class UpdateBranchRequest(val name: String? = null, val address: String? = null)

// ---- Customers ----

/** A workshop customer. Customers belong to one branch. */
@Serializable
data class CustomerDto(
    val id: String,
    val branchId: String,
    val name: String,
    val phone: String,
    val email: String,
    val vehicleCount: Int = 0,
    val createdAt: Long,
)

/** [email] is required: it's how the customer signs in to the app and gets job updates. */
@Serializable
data class CreateCustomerRequest(
    val branchId: String,
    val name: String,
    val phone: String,
    val email: String = "",
)

/** Changes a customer's details; leave a field null to keep it. */
@Serializable
data class UpdateCustomerRequest(
    val name: String? = null,
    val phone: String? = null,
    val email: String? = null,
)

// ---- Vehicles ----

/** A customer's vehicle. It belongs to the same branch as its customer. */
@Serializable
data class VehicleDto(
    val id: String,
    val branchId: String,
    val customerId: String,
    val customerName: String,
    val customerPhone: String,
    /** Where the customer signs in to the app and gets job emails; empty if the workshop has none. */
    val customerEmail: String = "",
    /** Number plate, stored in capitals without spaces or dashes, e.g. "KL07AB1234". */
    val registrationNumber: String,
    val make: String,
    val model: String,
    val year: Int? = null,
    val color: String = "",
    val createdAt: Long,
    val status: VehicleStatus = VehicleStatus.CHECKED_IN,
    /** Optional note from staff with the last status change, e.g. "Brake pads replaced". */
    val statusNote: String = "",
    val statusUpdatedAt: Long = 0,
)

/** Moves a vehicle to [status] and notifies its owner. */
@Serializable
data class UpdateVehicleStatusRequest(val status: VehicleStatus, val note: String = "")

@Serializable
data class CreateVehicleRequest(
    val customerId: String,
    val registrationNumber: String,
    val make: String,
    val model: String,
    val year: Int? = null,
    val color: String = "",
)

// ---- Customer app: phone (code or Firebase), email + password, or Google ----

/** Asks the server to send a sign-in code to this mobile number (WhatsApp or SMS). */
@Serializable
data class RequestCodeRequest(val phone: String)

@Serializable
data class VerifyCodeRequest(val phone: String, val code: String)

/** Sign-in after Firebase Phone Auth checked the code: the Firebase ID token proves the phone number. */
@Serializable
data class FirebaseSignInRequest(val idToken: String)

/** Creates an account; a code is emailed to confirm the address before it can be used. */
@Serializable
data class CustomerSignUpRequest(val name: String, val email: String, val password: String)

@Serializable
data class CustomerLoginRequest(val email: String, val password: String)

/** Confirms the email address with the code sent to it, and signs in. */
@Serializable
data class VerifyEmailRequest(val email: String, val code: String)

/** For "send the code again" and "forgot password". Always succeeds, so it doesn't reveal who has an account. */
@Serializable
data class EmailRequest(val email: String)

/** Sets a new password with the code from the "forgot password" email, and signs in. */
@Serializable
data class ResetCustomerPasswordRequest(val email: String, val code: String, val newPassword: String)

/** Which customer sign-in methods the server offers. */
@Serializable
data class CustomerAuthOptions(val google: Boolean = false)

/** The ID token from Google sign-in on the phone (Credential Manager on Android). */
@Serializable
data class GoogleSignInRequest(val idToken: String)

/**
 * The signed-in customer: they signed in with either a verified phone number or a verified email
 * (the other is empty), and see every vehicle a workshop recorded under it.
 */
@Serializable
data class CustomerProfile(
    val phone: String = "",
    val email: String = "",
    /** The name on the account, or from a workshop's records. */
    val name: String,
    /** Workshops that have this customer on record. */
    val workshops: List<String>,
)

@Serializable
data class CustomerTokenResponse(
    val accessToken: String,
    val refreshToken: String,
    val expiresIn: Long,
    val tokenType: String = "Bearer",
    val profile: CustomerProfile,
)

/** One of the customer's own vehicles, as a workshop recorded it. */
@Serializable
data class MyVehicleDto(
    val id: String,
    val registrationNumber: String,
    val make: String,
    val model: String,
    val year: Int? = null,
    val color: String = "",
    val workshopName: String,
    val status: VehicleStatus = VehicleStatus.CHECKED_IN,
    val statusNote: String = "",
    val statusUpdatedAt: Long = 0,
)

// ---- Push notifications ----

/** The app's Firebase Cloud Messaging token for this device. */
@Serializable
data class RegisterDeviceRequest(val token: String, val platform: DevicePlatform)

@Serializable
data class UnregisterDeviceRequest(val token: String)

@Serializable
enum class DevicePlatform { ANDROID, IOS }

@Serializable
enum class NotificationKind { VEHICLE_STATUS, ANNOUNCEMENT, SERVICE_JOB }

/** A notification in the customer's in-app inbox; the same text is pushed to their phone. */
@Serializable
data class CustomerNotificationDto(
    val id: String,
    val kind: NotificationKind,
    val title: String,
    val body: String,
    val vehicleId: String? = null,
    val createdAt: Long,
    val read: Boolean,
)

/** Sends a message to every customer of a branch, or of all the sender's branches if [branchId] is null. */
@Serializable
data class SendAnnouncementRequest(val title: String, val body: String, val branchId: String? = null)

@Serializable
data class AnnouncementResult(val customers: Int, val devices: Int)

// ---- Errors ----

@Serializable
data class ErrorResponse(val error: String, val message: String)
