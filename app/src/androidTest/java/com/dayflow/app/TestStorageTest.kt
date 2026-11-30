package com.dayflow.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dayflow.app.data.Repo
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** Guard for ISS-33: if this fails, the other tests would be resetting the real app database. */
@RunWith(AndroidJUnit4::class)
class TestStorageTest {
    @Test fun testsUseAnInMemoryDatabase() {
        assertNull("tests must not open dayflow.db", Repo.db.openHelper.databaseName)
    }
}
