package org.adaway.db

import android.content.Context
import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.adaway.db.dao.HostEntryDao
import org.adaway.db.dao.HostListItemDao
import org.adaway.db.dao.HostsSourceDao
import org.adaway.db.entity.HostListItem
import org.adaway.db.entity.HostsSource
import org.adaway.db.entity.HostsSource.Companion.USER_SOURCE_ID
import org.adaway.db.entity.HostsSource.Companion.USER_SOURCE_URL
import org.adaway.db.entity.ListType.ALLOWED
import org.adaway.db.entity.ListType.BLOCKED
import org.adaway.db.entity.ListType.REDIRECTED
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.rules.TestRule
import org.junit.runner.RunWith

/**
 * This class is a base class for testing database feature.
 *
 * @author Bruce BUJON (bruce.bujon(at)gmail(dot)com)
 */
@RunWith(AndroidJUnit4::class)
abstract class DbTest {
    @get:Rule
    val rule: TestRule = InstantTaskExecutorRule()

    protected lateinit var db: AppDatabase
    protected lateinit var hostsSourceDao: HostsSourceDao
    protected lateinit var hostListItemDao: HostListItemDao
    protected lateinit var hostEntryDao: HostEntryDao
    protected lateinit var blockedHostCount: Flow<Int>
    protected lateinit var allowedHostCount: Flow<Int>
    protected lateinit var redirectedHostCount: Flow<Int>
    protected lateinit var externalHostSource: HostsSource

    @Before
    fun init() {
        createDb()
        loadDao()
        createSources()
    }

    protected open fun createDb() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    protected open fun loadDao() {
        hostsSourceDao = db.hostsSourceDao()
        hostListItemDao = db.hostsListItemDao()
        hostEntryDao = db.hostEntryDao()
        blockedHostCount = hostListItemDao.observeBlockedHostCount()
        allowedHostCount = hostListItemDao.observeAllowedHostCount()
        redirectedHostCount = hostListItemDao.observeRedirectHostCount()
    }

    protected open fun createSources() {
        // Insert at least user source and external source to allow duplicate hosts to be inserted
        insertSource(USER_SOURCE_ID, USER_SOURCE_URL)
        insertSource(EXTERNAL_SOURCE_ID, "https://adaway.org/hosts.txt")
        externalHostSource = requireNotNull(getSourceFromId(EXTERNAL_SOURCE_ID))
    }

    @After
    fun closeDb() {
        db.close()
    }

    protected fun insertSource(id: Int, url: String) {
        val source = HostsSource().apply {
            this.id = id
            this.label = url
            this.url = url
            this.isEnabled = true
        }
        hostsSourceDao.insert(source)
    }

    protected fun insertBlockedHost(host: String, sourceId: Int) {
        val item = HostListItem().apply {
            this.type = BLOCKED
            this.host = host
            this.isEnabled = true
            this.sourceId = sourceId
        }
        hostListItemDao.insert(item)
    }

    protected fun insertAllowedHost(host: String, sourceId: Int) {
        val item = HostListItem().apply {
            this.type = ALLOWED
            this.host = host
            this.isEnabled = true
            this.sourceId = sourceId
        }
        hostListItemDao.insert(item)
    }

    protected fun insertRedirectedHost(host: String, redirection: String, sourceId: Int) {
        val item = HostListItem().apply {
            this.type = REDIRECTED
            this.host = host
            this.isEnabled = true
            this.redirection = redirection
            this.sourceId = sourceId
        }
        hostListItemDao.insert(item)
    }

    protected fun getSourceFromId(id: Int): HostsSource? =
        hostsSourceDao.getAll().firstOrNull { it.id == id }

    protected fun <T> awaitFirst(flow: Flow<T>): T = runBlocking { flow.first() }

    companion object {
        const val EXTERNAL_SOURCE_ID = 2
    }
}
