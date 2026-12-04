package com.zeezaglobal.axleos.customers

import com.zeezaglobal.axleos.api.CreateCustomerRequest
import com.zeezaglobal.axleos.api.ResetPasswordRequest
import com.zeezaglobal.axleos.api.CustomerDto
import com.zeezaglobal.axleos.api.UpdateCustomerRequest
import com.zeezaglobal.axleos.auth.PasswordHasher
import com.zeezaglobal.axleos.auth.Permission
import com.zeezaglobal.axleos.auth.UserPrincipal
import com.zeezaglobal.axleos.auth.canAccessBranch
import com.zeezaglobal.axleos.auth.require
import com.zeezaglobal.axleos.auth.requireBranchAccess
import com.zeezaglobal.axleos.branches.BranchRepository
import com.zeezaglobal.axleos.customerapp.CustomerAccountRepository
import com.zeezaglobal.axleos.customerapp.CustomerRefreshTokenRepository
import com.zeezaglobal.axleos.db.AppDatabase
import com.zeezaglobal.axleos.plugins.BadRequest
import com.zeezaglobal.axleos.plugins.Conflict
import com.zeezaglobal.axleos.plugins.NotFound
import com.zeezaglobal.axleos.plugins.Validation

class CustomerService(
    private val db: AppDatabase,
    private val customers: CustomerRepository,
    private val branches: BranchRepository,
    private val countryCode: String,
    private val hasher: PasswordHasher,
    private val accounts: CustomerAccountRepository,
    private val sessions: CustomerRefreshTokenRepository,
) {
    /** Customers of one branch, or of every branch the caller can see. */
    suspend fun list(actor: UserPrincipal, branchId: String?): List<CustomerDto> {
        actor.require(Permission.CUSTOMER_READ)
        branchId?.let(actor::requireBranchAccess)
        return db.query {
            when {
                branchId != null -> customers.listInBranches(setOf(branchId))
                actor.role.isGlobal -> customers.listAll()
                else -> customers.listInBranches(actor.branchIds)
            }
        }
    }

    suspend fun get(actor: UserPrincipal, id: String): CustomerDto {
        actor.require(Permission.CUSTOMER_READ)
        return db.query { findVisible(actor, id) }
    }

    suspend fun create(actor: UserPrincipal, request: CreateCustomerRequest): CustomerDto {
        actor.require(Permission.CUSTOMER_CREATE)
        actor.requireBranchAccess(request.branchId)
        val name = request.name.trim()
        val phone = Validation.normalizePhone(request.phone, countryCode)
        val email = request.email.trim().lowercase()
        Validation.personName(name)
        Validation.phone(phone)
        // Optional: with it they can also sign in to the app by email, and get emails instead of WhatsApp/SMS.
        if (email.isNotEmpty()) Validation.email(email)

        return db.query {
            branches.findById(request.branchId) ?: throw NotFound("Branch not found")
            if (customers.findByPhone(request.branchId, phone) != null) {
                throw Conflict("A customer with this phone number already exists in this branch")
            }
            customers.create(request.branchId, name, phone, email)
        }
    }

    /** Fix a customer's details, e.g. add the email so they can see their vehicles in the app. */
    suspend fun update(actor: UserPrincipal, id: String, request: UpdateCustomerRequest): CustomerDto {
        actor.require(Permission.CUSTOMER_CREATE)
        return db.query {
            val current = findVisible(actor, id)
            val name = request.name?.trim() ?: current.name
            val phone = request.phone?.let { Validation.normalizePhone(it, countryCode) } ?: current.phone
            val email = request.email?.trim()?.lowercase() ?: current.email
            Validation.personName(name)
            Validation.phone(phone)
            if (email.isNotEmpty()) Validation.email(email)
            if (phone != current.phone && customers.findByPhone(current.branchId, phone) != null) {
                throw Conflict("A customer with this phone number already exists in this branch")
            }
            customers.update(id, name, phone, email)
            customers.findById(id)!!
        }
    }

    /**
     * Sets the password the customer signs in to the app with, using the email on their record.
     * Creates their app account if they don't have one. The workshop vouches for the email, so the
     * account counts as confirmed. Every other app session for that email ends.
     */
    suspend fun setPassword(actor: UserPrincipal, id: String, request: ResetPasswordRequest) {
        actor.require(Permission.CUSTOMER_SET_PASSWORD)
        PasswordHasher.validate(request.newPassword)
        val passwordHash = hasher.hash(request.newPassword)
        db.query {
            val customer = findVisible(actor, id)
            val email = customer.email.trim().lowercase()
            if (email.isEmpty()) throw BadRequest("Add the customer's email first: they sign in to the app with it")
            val account = accounts.findByEmail(email)
            if (account == null) {
                accounts.create(email, customer.name, passwordHash, googleSubject = null, emailVerified = true)
            } else {
                accounts.setPasswordHash(account.id, passwordHash)
                accounts.markVerified(account.id)
            }
            sessions.revokeAllFor(email)
        }
    }

    /** Customers outside the caller's branches look missing. Call inside a transaction. */
    fun findVisible(actor: UserPrincipal, id: String): CustomerDto {
        val customer = customers.findById(id)
        if (customer == null || !actor.canAccessBranch(customer.branchId)) throw NotFound("Customer not found")
        return customer
    }
}
