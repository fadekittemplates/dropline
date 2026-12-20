package com.haider.dropline.work

import com.haider.dropline.data.Account
import com.haider.dropline.data.AccountKind
import com.haider.dropline.data.Store
import com.haider.dropline.net.MetaClient

/**
 * Instagram Login tokens expire after 60 days unless refreshed.
 * Refreshes any Instagram-only account whose token is over 5 days old (best effort).
 */
object TokenKeeper {
    private const val REFRESH_AFTER_MS = 5L * 24 * 60 * 60 * 1000

    fun fresh(acc: Account, meta: MetaClient = MetaClient(), now: Long = System.currentTimeMillis()): Account {
        if (acc.kind != AccountKind.INSTAGRAM_ONLY) return acc
        if (now - acc.tokenRefreshedAt < REFRESH_AFTER_MS) return acc
        return try {
            val updated = acc.copy(token = meta.refreshInstagramToken(acc.token), tokenRefreshedAt = now)
            Store.saveAccount(updated)
            updated
        } catch (e: Exception) {
            acc // keep the old token; posting will report it if it's really expired
        }
    }

    fun refreshAll() {
        Store.accounts.value.forEach { fresh(it) }
    }
}
