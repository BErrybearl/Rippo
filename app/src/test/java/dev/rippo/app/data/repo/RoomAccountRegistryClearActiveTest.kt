package dev.rippo.app.data.repo

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.rippo.app.data.local.db.RippoDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RoomAccountRegistryClearActiveTest {

    private lateinit var db: RippoDatabase

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = RippoDatabase.createInMemory(context, allowMainThreadQueries = true)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun clearActiveClearsOnlyActiveFlagAndKeepsAccountRows() = runTest {
        val registry = RoomAccountRegistry(db.accountDao())
        registry.register(
            uid = "a1",
            screenName = "Alice",
            encryptedTokenRef = "encrypted-ref:a1",
            isActive = true,
            lastUsedAtMillis = 100L,
            followCount = 2L,
            followerCount = 3L
        )
        registry.register(
            uid = "a2",
            screenName = "Bob",
            encryptedTokenRef = "encrypted-ref:a2",
            lastUsedAtMillis = 50L
        )
        assertNotNull(registry.getActive())

        registry.clearActive()

        assertNull(registry.getActive())
        val all = registry.observeAll().first()
        assertEquals(2, all.size)
        assertTrue(all.none { it.isActive })
        val alice = all.first { it.uid == "a1" }
        assertEquals("Alice", alice.screenName)
        assertEquals(2L, alice.followCount)
        assertEquals(3L, alice.followerCount)
    }

    @Test
    fun clearActiveOnEmptyRegistryIsNoOp() = runTest {
        val registry = RoomAccountRegistry(db.accountDao())

        registry.clearActive()

        assertNull(registry.getActive())
        assertTrue(registry.observeAll().first().isEmpty())
    }
}
