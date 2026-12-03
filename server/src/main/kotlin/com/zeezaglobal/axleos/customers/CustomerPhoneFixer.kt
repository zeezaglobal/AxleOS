package com.zeezaglobal.axleos.customers

import com.zeezaglobal.axleos.db.AppDatabase
import com.zeezaglobal.axleos.db.Customers
import com.zeezaglobal.axleos.plugins.Validation
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import org.slf4j.LoggerFactory

/**
 * Customers sign in to the app with an international number ("+919526920286") and see the vehicles
 * recorded under exactly that number. Records saved without the country code ("9526920286") would
 * never match, so on start this rewrites them the way new records are saved.
 *
 * A number that still isn't valid after that, or that would clash with another customer of the
 * same branch, is left alone and logged for someone to fix by hand.
 */
class CustomerPhoneFixer(private val db: AppDatabase, private val countryCode: String) {
    private val log = LoggerFactory.getLogger(CustomerPhoneFixer::class.java)

    fun run() {
        transaction(db.database) {
            val rows = Customers.selectAll().map { Triple(it[Customers.id], it[Customers.branchId], it[Customers.phone]) }
            val taken = rows.map { (_, branch, phone) -> branch to phone }.toMutableSet()
            for ((id, branch, phone) in rows) {
                if (phone.startsWith("+")) continue
                val fixed = Validation.normalizePhone(phone.trim(), countryCode)
                val valid = runCatching { Validation.phone(fixed) }.isSuccess
                when {
                    !valid -> log.warn("Customer {} has an invalid phone number {}; fix it by hand", id, phone)
                    (branch to fixed) in taken -> log.warn("Customer {} ({}) duplicates {} in the same branch; fix it by hand", id, phone, fixed)
                    else -> {
                        Customers.update({ Customers.id eq id }) { it[Customers.phone] = fixed }
                        taken += branch to fixed
                        log.info("Customer {}: phone {} saved as {}", id, phone, fixed)
                    }
                }
            }
        }
    }
}
