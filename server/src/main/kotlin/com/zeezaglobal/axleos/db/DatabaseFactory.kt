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
            SchemaUtils.create(Users, Branches, UserBranches, RefreshTokens, Customers, Vehicles, PhoneCodes, CustomerRefreshTokens)
        }
    }

    /** Runs a blocking JDBC transaction off the request thread. */
    suspend fun <T> query(block: () -> T): T = withContext(Dispatchers.IO) {
        transaction(database) { block() }
    }
}
