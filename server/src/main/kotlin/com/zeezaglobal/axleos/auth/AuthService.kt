package com.zeezaglobal.axleos.auth

import com.zeezaglobal.axleos.api.ChangePasswordRequest
import com.zeezaglobal.axleos.api.LoginRequest
import com.zeezaglobal.axleos.api.RegisterRequest
import com.zeezaglobal.axleos.api.TokenResponse
import com.zeezaglobal.axleos.api.UserDto
import com.zeezaglobal.axleos.branches.BranchRepository
import com.zeezaglobal.axleos.db.AppDatabase
import com.zeezaglobal.axleos.plugins.BadRequest
import com.zeezaglobal.axleos.plugins.Conflict
import com.zeezaglobal.axleos.plugins.NotFound
import com.zeezaglobal.axleos.plugins.Unauthorized
import com.zeezaglobal.axleos.plugins.Validation
import com.zeezaglobal.axleos.users.UserRecord
import com.zeezaglobal.axleos.users.UserRepository

class AuthService(
    private val db: AppDatabase,
    private val users: UserRepository,
    private val branches: BranchRepository,
    private val refreshTokens: RefreshTokenRepository,
    private val hasher: PasswordHasher,
    private val tokens: TokenService,
) {
    /**
     * Public sign-up for a new workshop. Always creates a Branch Owner with one new branch,
     * so sign-up can never grant access to existing branches or higher roles.
     */
    suspend fun register(request: RegisterRequest): TokenResponse {
        val email = UserRepository.normalizeEmail(request.email)
        val name = request.name.trim()
        Validation.personName(name)
        Validation.email(email)
        PasswordHasher.validate(request.password)
        Validation.branch(request.branchName, request.branchAddress)

        val passwordHash = hasher.hash(request.password)
        return db.query {
            if (users.findByEmail(email) != null) throw Conflict("An account with this email already exists")
            val branch = branches.create(request.branchName, request.branchAddress)
            val owner = users.create(email, passwordHash, name, Role.BRANCH_OWNER, setOf(branch.id))
            issueTokens(owner)
        }
    }

    suspend fun login(request: LoginRequest): TokenResponse = db.query {
        val user = users.findByEmail(request.email)
        if (user == null) {
            hasher.verifyDummy(request.password)
            throw Unauthorized(INVALID_LOGIN)
        }
        // Same message for a wrong password and a deactivated account, so neither is confirmed.
        if (!hasher.verify(request.password, user.passwordHash) || !user.active) throw Unauthorized(INVALID_LOGIN)
        issueTokens(user)
    }

    /**
     * Swaps a refresh token for a new pair. Each refresh token works once. If a used one comes
     * back, it was probably stolen, so every session for that user is ended.
     */
    suspend fun refresh(refreshToken: String): TokenResponse {
        // Returns null instead of throwing: an exception would roll back the revokeAllForUser below.
        val response = db.query {
            val record = refreshTokens.findByHash(tokens.hashRefreshToken(refreshToken))
                ?: return@query null
            if (record.revoked) {
                refreshTokens.revokeAllForUser(record.userId)
                return@query null
            }
            if (record.expiresAt < System.currentTimeMillis()) return@query null

            val user = users.findById(record.userId)
            if (user == null || !user.active) return@query null

            refreshTokens.revoke(record.id)
            issueTokens(user)
        }
        return response ?: throw Unauthorized(INVALID_REFRESH)
    }

    suspend fun logout(refreshToken: String) = db.query {
        refreshTokens.findByHash(tokens.hashRefreshToken(refreshToken))?.let { refreshTokens.revoke(it.id) }
    }

    suspend fun me(principal: UserPrincipal): UserDto = db.query {
        users.findById(principal.id)?.toDto() ?: throw NotFound("User not found")
    }

    /** Ends every other session and returns new tokens for this one. */
    suspend fun changePassword(principal: UserPrincipal, request: ChangePasswordRequest): TokenResponse = db.query {
        val user = users.findById(principal.id) ?: throw Unauthorized()
        if (!hasher.verify(request.currentPassword, user.passwordHash)) throw BadRequest("Current password is incorrect")
        PasswordHasher.validate(request.newPassword)
        users.setPasswordHash(user.id, hasher.hash(request.newPassword))
        refreshTokens.revokeAllForUser(user.id)
        issueTokens(user)
    }

    /** Must be called inside a transaction. */
    private fun issueTokens(user: UserRecord): TokenResponse {
        val refreshToken = tokens.newRefreshToken()
        refreshTokens.create(
            userId = user.id,
            tokenHash = tokens.hashRefreshToken(refreshToken),
            expiresAt = System.currentTimeMillis() + tokens.refreshTokenTtlMillis,
        )
        return TokenResponse(
            accessToken = tokens.createAccessToken(user.id, user.role),
            refreshToken = refreshToken,
            expiresIn = tokens.accessTokenTtlSeconds,
            user = user.toDto(),
        )
    }

    private companion object {
        const val INVALID_LOGIN = "Invalid email or password"
        const val INVALID_REFRESH = "Invalid or expired refresh token"
    }
}
