package dev.zophop.data

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.zophop.domain.model.Workflow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [33], manifest = Config.NONE)
class WorkflowOrderingTest {
    private lateinit var db: AppDatabase
    private lateinit var repo: RoomWorkflowRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        db =
            Room
                .inMemoryDatabaseBuilder(context, AppDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        repo = RoomWorkflowRepository(db.workflowDao(), db.preconditionDao())
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun workflowListing_ordersByCreatedAtDesc_andDoesNotJumpWhenEditedOrToggled() =
        runTest {
            val oldest =
                Workflow(
                    id = "wf_oldest",
                    name = "Oldest Workflow",
                    isEnabled = true,
                    createdAt = 1_000L,
                    updatedAt = 1_000L,
                )
            val middle =
                Workflow(
                    id = "wf_middle",
                    name = "Middle Workflow",
                    isEnabled = true,
                    createdAt = 2_000L,
                    updatedAt = 2_000L,
                )
            val newest =
                Workflow(
                    id = "wf_newest",
                    name = "Newest Workflow",
                    isEnabled = true,
                    createdAt = 3_000L,
                    updatedAt = 3_000L,
                )

            repo.saveWorkflow(oldest)
            repo.saveWorkflow(middle)
            repo.saveWorkflow(newest)

            assertEquals(
                listOf("wf_newest", "wf_middle", "wf_oldest"),
                repo.getAllWorkflowsFlow().first().map { it.id },
            )
            assertEquals(
                listOf("wf_newest", "wf_middle", "wf_oldest"),
                repo.getActiveWorkflows().map { it.id },
            )

            // Edit the oldest workflow (which refreshes updatedAt via saveWorkflow)
            repo.saveWorkflow(oldest.copy(name = "Oldest Workflow Edited"))

            assertEquals(
                listOf("wf_newest", "wf_middle", "wf_oldest"),
                repo.getAllWorkflowsFlow().first().map { it.id },
            )
            assertEquals(
                listOf("wf_newest", "wf_middle", "wf_oldest"),
                repo.getActiveWorkflows().map { it.id },
            )

            // Toggle the middle workflow off and back on (also updates updatedAt)
            repo.setWorkflowEnabled("wf_middle", false)
            assertEquals(
                listOf("wf_newest", "wf_middle", "wf_oldest"),
                repo.getAllWorkflowsFlow().first().map { it.id },
            )
            assertEquals(
                listOf("wf_newest", "wf_oldest"),
                repo.getActiveWorkflows().map { it.id },
            )

            repo.setWorkflowEnabled("wf_middle", true)
            assertEquals(
                listOf("wf_newest", "wf_middle", "wf_oldest"),
                repo.getAllWorkflowsFlow().first().map { it.id },
            )
            assertEquals(
                listOf("wf_newest", "wf_middle", "wf_oldest"),
                repo.getActiveWorkflows().map { it.id },
            )
        }
}
