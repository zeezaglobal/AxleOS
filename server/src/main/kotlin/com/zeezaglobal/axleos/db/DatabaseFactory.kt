package com.zeezaglobal.axleos.db

import com.zeezaglobal.axleos.config.DatabaseConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.transactions.transaction

class AppDatabase(config: DatabaseConfig) {
    val database: Database = Database.connect(
        url = config.url,
        user = config.user,
        password = config.password,
    )

    init {
        transaction(database) {
            // Also adds columns introduced since the database was created (e.g. vehicles.status).
            @Suppress("DEPRECATION")
            SchemaUtils.createMissingTablesAndColumns(
                Users, Branches, UserBranches, RefreshTokens, Customers, Vehicles,
                CustomerAccounts, EmailCodes, CustomerRefreshTokens, DeviceTokens, CustomerNotifications,
                StaffDeviceTokens, Jobs, JobVideos, Quotes, Appointments,
            )
        }
    }

    /** Runs a blocking JDBC transaction off the request thread. */
    suspend fun <T> query(block: () -> T): T = withContext(Dispatchers.IO) {
        transaction(database) { block() }
    }
}
