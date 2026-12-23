package com.devsstream.pos.data

import com.devsstream.pos.backend.FakeData
import com.devsstream.pos.backend.HttpException
import com.devsstream.pos.backend.PosApi
import com.devsstream.pos.domain.Catalog
import com.devsstream.pos.domain.TrustedClock
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

/** The last catalog we received is kept in Room, so selling works offline. */
@Singleton
class CatalogRepository @Inject constructor(
    db: PosDatabase,
    private val api: PosApi,
    private val clock: TrustedClock,
    private val orders: OrderRepository,
) {
    private val dao = db.catalogAndCart()

    val catalog: Flow<Catalog?> = dao.observeCatalog().map(::decode)

    suspend fun current(): Catalog? = decode(dao.catalog())

    suspend fun refresh() {
        val response = api.getCatalog()
        clock.sync(response.serverTime)
        // Before the catalog is saved, so the seed sales come before any new sale.
        orders.seed(FakeData.seedOrders(), response.catalog)
        dao.saveCatalog(CatalogEntity(json = Json.encodeToString(response.catalog)))
    }

    suspend fun refreshUntilSuccess() {
        while (true) {
            try {
                return refresh()
            } catch (_: IOException) {
            } catch (_: HttpException) {
            }
            delay(RETRY_MILLIS)
        }
    }

    private fun decode(json: String?): Catalog? = json?.let { Json.decodeFromString<Catalog>(it) }

    private companion object {
        const val RETRY_MILLIS = 3_000L
    }
}
