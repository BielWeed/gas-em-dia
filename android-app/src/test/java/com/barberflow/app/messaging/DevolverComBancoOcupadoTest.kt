package com.barberflow.app.messaging

import android.content.BroadcastReceiver
import android.os.Bundle
import androidx.room.Room
import com.barberflow.app.data.AppDatabase
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowBroadcastPendingResult
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/** 02/01/2027 (portado do Barber Flow 0.6.0): o botão "Já atendi, devolver ao robô" quando o banco demora mais que o prazo do Android. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DevolverComBancoOcupadoTest : OwnerNoticeHarness() {
    private val held = CountDownLatch(1)
    private val release = CountDownLatch(1)
    private val depth = ThreadLocal.withInitial { 0 }

    /** Este fio está na gravação que devolve a conversa: o Room também abre transações próprias, em outro fio. */
    private val returning = ThreadLocal.withInitial { false }

    @Volatile private var holdTheReturn = false

    @Before
    fun listenToTheDatabase() {
        // O mesmo banco já preenchido, reaberto com a escuta dos comandos.
        val name = db.openHelper.databaseName
        db.close()
        db = Room.databaseBuilder(context, AppDatabase::class.java, name).setQueryCallback({ sql, _ -> onSql(sql) }, { it.run() }).build()
        bindings = ConversationBindings(db, onLeftWaiting = { StoreRequestAlerts(context).ownerReturned(it) })
        // O fio único e o relógio de verdade do botão.
        ReturnToRobotReceiver.resetForTest()
        ReturnToRobotReceiver.databaseProvider = { db }
    }

    @After
    fun letGo() {
        release.countDown()
    }

    /** Prende a devolução com tudo escrito, no instante de confirmar a gravação. */
    private fun onSql(sql: String) {
        if (sql.startsWith("BEGIN")) depth.set(depth.get()!! + 1)
        if (sql == "END TRANSACTION") depth.set(depth.get()!! - 1)
        if (sql.startsWith("DELETE FROM conversation_sessions WHERE conversationId")) returning.set(true)
        if (depth.get() == 0) returning.set(false)
        if (holdTheReturn && sql == "TRANSACTION SUCCESSFUL" && depth.get() == 1 && returning.get()!!) {
            holdTheReturn = false
            held.countDown()
            release.await(30, TimeUnit.SECONDS)
        }
    }

    /** Um toque entregue como o Android entrega; o que volta termina quando o aplicativo responde a ele. */
    private fun tap(): Future<*> {
        val pending = ReflectionHelpers.callStaticMethod<BroadcastReceiver.PendingResult>(
            ShadowBroadcastPendingResult::class.java, "create",
            ClassParameter.from(Int::class.javaPrimitiveType, 0), ClassParameter.from(String::class.java, null),
            ClassParameter.from(Bundle::class.java, null), ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        val receiver = ReturnToRobotReceiver()
        ReflectionHelpers.callInstanceMethod<Any?>(
            receiver, "setPendingResult", ClassParameter.from(BroadcastReceiver.PendingResult::class.java, pending),
        )
        receiver.onReceive(context, ReturnToRobotReceiver.intentFor(context, chat))
        return ReflectionHelpers.callInstanceMethod(Shadow.extract(pending), "getFuture")
    }

    private fun holdTheFirstTap(): Future<*> {
        runBlocking { say(chat, "atendente") }
        assertNotNull("o aviso de quem espera", storeRequestPosted())
        holdTheReturn = true
        val first = tap()
        assertTrue("o banco precisa prender a gravação", held.await(10, TimeUnit.SECONDS))
        return first
    }

    /** Solta o banco e espera os toques acabarem, antes de o banco do teste fechar. */
    private fun releaseAndCheckReturned() {
        assertEquals("o banco ainda estava preso", 1L, release.count)
        release.countDown()
        val idle = CountDownLatch(1)
        ReturnToRobotReceiver.background(Runnable { idle.countDown() })
        assertTrue(idle.await(15, TimeUnit.SECONDS))
        assertNull("a conversa foi devolvida", runBlocking { db.dao().conversation(chat) })
        assertNull("o aviso de quem espera precisa sair", storeRequestPosted())
    }

    @Test(timeout = 90_000)
    fun `toque com o banco preso responde ao Android no prazo e ainda devolve`() {
        val first = holdTheFirstTap()
        first.get(15, TimeUnit.SECONDS)
        releaseAndCheckReturned()
    }

    @Test(timeout = 90_000)
    fun `segundo toque na fila atras de um banco preso tambem responde ao Android no prazo`() {
        val first = holdTheFirstTap()
        val second = tap()
        second.get(15, TimeUnit.SECONDS)
        first.get(1, TimeUnit.SECONDS)
        releaseAndCheckReturned()
    }
}
