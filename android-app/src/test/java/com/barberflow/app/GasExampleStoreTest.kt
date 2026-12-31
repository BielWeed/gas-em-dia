package com.barberflow.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.adega.data.OrderStore
import com.barberflow.app.adega.domain.OrderStatus
import com.barberflow.app.adega.domain.PaymentMethod
import com.barberflow.app.data.AppDatabase
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.Instant

/** A revenda inventada de `modelos/` abre no aplicativo, com as contas fechando, e volta igual depois de exportada. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class GasExampleStoreTest {
    @Test
    fun `revenda de exemplo restaura inteira`() = runBlocking {
        val json = File("../modelos/revenda-pronta.json").readText()
        val source = JSONObject(json)
        val now = Instant.parse(source.getString("exportedAt")).toEpochMilli() + 9 * 3_600_000L
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            LocalDataTransfer(db, now = { now }).restoreJson(json)
            val orders = source.getJSONObject("tables").getJSONArray("orders")
            val store = OrderStore(db)
            // Ler o pedido monta o domínio, que recusa conta que não fecha.
            val read = (0 until orders.length()).map { requireNotNull(store.order(orders.getJSONObject(it).getString("id"))) }
            assertEquals(3, read.count { it.order.status.isOpen })
            assertTrue(read.any { it.order.paymentMethod == PaymentMethod.GAS_VOUCHER && it.order.voucherCents > 0L })
            assertTrue(read.count { it.order.status == OrderStatus.DELIVERED } > 200)
            val back = JSONObject(LocalDataTransfer(db, now = { now }).exportJson()).getJSONObject("tables")
            assertEquals(orders.length(), back.getJSONArray("orders").length())
            assertEquals(1, back.getJSONArray("store_settings").getJSONObject(0).getInt("acceptGasVoucher"))
        } finally {
            db.close()
        }
    }
}
