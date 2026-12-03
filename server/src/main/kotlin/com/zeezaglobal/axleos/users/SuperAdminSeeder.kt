package com.zeezaglobal.axleos.users

import com.zeezaglobal.axleos.auth.PasswordHasher
import com.zeezaglobal.axleos.auth.Role
import com.zeezaglobal.axleos.config.AppConfig
import com.zeezaglobal.axleos.config.BootstrapAdmin
import com.zeezaglobal.axleos.db.AppDatabase
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.slf4j.LoggerFactory

/** Creates the first super admin when the database has no users, so someone can log in. */
class SuperAdminSeeder(
    private val db: AppDatabase,
    private val users: UserRepository,
    private val hasher: PasswordHasher,
) {
    private val log = LoggerFactory.getLogger(SuperAdminSeeder::class.java)

    fun seedIfEmpty(admin: BootstrapAdmin) {
        transaction(db.database) {
            if (users.count() > 0) return@transaction

            val generated = admin.password == null
            val password = admin.password ?: AppConfig.randomSecret().take(20)
            PasswordHasher.validate(password)
            users.create(admin.email, hasher.hash(password), admin.name, Role.SUPER_ADMIN, emptySet())

            if (generated) {
                log.warn(
                    "Created super admin {} with generated password: {}  (shown once; change it after logging in, " +
                        "or set SUPERADMIN_PASSWORD before the first start)",
                    admin.email, password,
                )
            } else {
                log.info("Created super admin {}", admin.email)
            }
        }
    }
}
