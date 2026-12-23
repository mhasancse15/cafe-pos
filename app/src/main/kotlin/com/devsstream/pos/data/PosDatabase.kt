package com.devsstream.pos.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Update
import androidx.room.Upsert
import com.devsstream.pos.domain.Discount
import com.devsstream.pos.domain.PricedOption
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.Json

data class DayTotals(
    val payable: Long,
    val orders: Int,
    val unsynced: Int,
    val cash: Long,
    val card: Long,
)

data class TopItem(val name: String, val units: Int)

@Dao
interface OrderDao {
    @Insert suspend fun insertOrder(order: OrderEntity)
    @Insert suspend fun insertLines(lines: List<OrderLineEntity>)
    @Insert suspend fun insertPayment(payment: PaymentEntity)
    @Update suspend fun updateOrder(order: OrderEntity)
    @Update suspend fun updatePayment(payment: PaymentEntity)

    @Transaction
    @Query("SELECT * FROM orders WHERE clientOrderId = :id")
    suspend fun order(id: String): FullOrder?

    @Transaction
    @Query("SELECT * FROM orders WHERE clientOrderId = :id")
    fun observeOrder(id: String): Flow<FullOrder?>

    @Transaction
    @Query("SELECT * FROM orders WHERE status = 'OPEN' LIMIT 1")
    suspend fun openOrder(): FullOrder?

    @Query("SELECT clientOrderId FROM orders WHERE status = 'OPEN' LIMIT 1")
    fun observeOpenOrderId(): Flow<String?>

    @Transaction
    @Query("SELECT * FROM orders WHERE businessDay IS NOT NULL ORDER BY seq DESC")
    fun observeSales(): Flow<List<FullOrder>>

    @Query("SELECT * FROM payments WHERE ref = :ref")
    suspend fun payment(ref: String): PaymentEntity?

    @Query("SELECT * FROM payments WHERE state = 'CHARGING'")
    suspend fun chargingPayments(): List<PaymentEntity>

    // ---- Receipt numbers ----

    @Query("SELECT last FROM receipt_counters WHERE businessDay = :day")
    suspend fun lastReceipt(day: String): Int?

    @Upsert suspend fun saveReceiptCounter(counter: ReceiptCounterEntity)

    // ---- Upload ----

    @Transaction
    @Query("SELECT * FROM orders WHERE status = 'PENDING' ORDER BY seq LIMIT 1")
    suspend fun oldestPending(): FullOrder?

    @Query("UPDATE orders SET status = 'SYNCED', serverOrderNo = :serverOrderNo, lastSyncError = NULL WHERE clientOrderId = :id")
    suspend fun markSynced(id: String, serverOrderNo: String)

    @Query(
        """UPDATE orders SET syncAttempts = syncAttempts + 1, lastSyncError = :error,
           status = CASE WHEN syncAttempts + 1 >= :maxAttempts THEN 'FAILED' ELSE 'PENDING' END
           WHERE clientOrderId = :id AND status = 'PENDING'"""
    )
    suspend fun recordSyncFailure(id: String, error: String, maxAttempts: Int)

    @Query("UPDATE orders SET status = 'PENDING', syncAttempts = 0 WHERE clientOrderId = :id AND status = 'FAILED'")
    suspend fun retry(id: String)

    // ---- Summary. businessDay is set only on paid orders. ----

    @Query("SELECT DISTINCT businessDay FROM orders WHERE businessDay IS NOT NULL ORDER BY businessDay DESC")
    fun observeBusinessDays(): Flow<List<String>>

    @Query(
        """SELECT
           (SELECT COALESCE(SUM(payable), 0) FROM orders WHERE businessDay = :day) AS payable,
           (SELECT COUNT(*) FROM orders WHERE businessDay = :day) AS orders,
           (SELECT COUNT(*) FROM orders WHERE businessDay = :day AND status != 'SYNCED') AS unsynced,
           (SELECT COALESCE(SUM(p.amount), 0) FROM payments p JOIN orders o USING (clientOrderId)
              WHERE o.businessDay = :day AND p.state = 'APPROVED' AND p.type = 'CASH') AS cash,
           (SELECT COALESCE(SUM(p.amount), 0) FROM payments p JOIN orders o USING (clientOrderId)
              WHERE o.businessDay = :day AND p.state = 'APPROVED' AND p.type = 'CARD') AS card"""
    )
    fun observeTotals(day: String): Flow<DayTotals>

    /** Units sold, free bakery units included. Ties go to the name that sorts first. */
    @Query(
        """SELECT l.productName AS name, SUM(l.quantity) AS units
           FROM order_lines l JOIN orders o USING (clientOrderId)
           WHERE o.businessDay = :day
           GROUP BY l.productId ORDER BY units DESC, name LIMIT 1"""
    )
    fun observeTopItem(day: String): Flow<TopItem?>
}

@Dao
interface CatalogAndCartDao {
    @Query("SELECT json FROM catalog") fun observeCatalog(): Flow<String?>
    @Query("SELECT json FROM catalog") suspend fun catalog(): String?
    @Upsert suspend fun saveCatalog(catalog: CatalogEntity)

    @Query("SELECT json FROM cart") fun observeCart(): Flow<String?>
    @Query("SELECT json FROM cart") suspend fun cart(): String?
    @Upsert suspend fun saveCart(cart: CartEntity)
    @Query("DELETE FROM cart") suspend fun clearCart()
}

class Converters {
    @TypeConverter fun instantToMillis(value: Instant?): Long? = value?.toEpochMilli()
    @TypeConverter fun millisToInstant(value: Long?): Instant? = value?.let(Instant::ofEpochMilli)
    @TypeConverter fun optionsToJson(value: List<PricedOption>): String = Json.encodeToString(value)
    @TypeConverter fun jsonToOptions(value: String): List<PricedOption> = Json.decodeFromString(value)
    @TypeConverter fun discountsToJson(value: List<Discount>): String = Json.encodeToString(value)
    @TypeConverter fun jsonToDiscounts(value: String): List<Discount> = Json.decodeFromString(value)
    @TypeConverter fun discountToJson(value: Discount?): String? = value?.let { Json.encodeToString(it) }
    @TypeConverter fun jsonToDiscount(value: String?): Discount? = value?.let { Json.decodeFromString(it) }
}

@Database(
    entities = [
        OrderEntity::class, OrderLineEntity::class, PaymentEntity::class,
        ReceiptCounterEntity::class, CatalogEntity::class, CartEntity::class,
    ],
    version = 1,
)
@TypeConverters(Converters::class)
abstract class PosDatabase : RoomDatabase() {
    abstract fun orders(): OrderDao
    abstract fun catalogAndCart(): CatalogAndCartDao
}
