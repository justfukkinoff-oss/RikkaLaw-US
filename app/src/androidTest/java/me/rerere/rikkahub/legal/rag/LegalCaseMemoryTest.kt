package me.rerere.rikkahub.legal.rag

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LegalCaseMemoryTest {
    @Test fun isolateMattersAndProjectsAndPersistAcrossNewInstances() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "case-memory-${System.nanoTime()}.db"
        val first = LegalIndex(context, name)
        val second = LegalIndex(context, name)
        try {
            val memory = LegalCaseMemory(first)
            first.createProject("library", "Library", "", "", false)
            first.createProject("other", "Other", "", "", false)
            val prepared = LegalChunker.prepare(listOf(LegalChunker.Page(1, "The hearing was continued.")))
            val order = first.insertDocument(LegalIndex.NewDocument(
                "library", "Continuance order", "/synthetic-order", "text/plain", "test-order",
                "order", prepared, LegalChunker.chunk(prepared), emptyList(), 0,
            ))
            val source = LegalCaseMemory.Source(order, "p. 1")
            assertEquals(1, memory.save("library", "case-a", "A", "chronology", "Hearing continued", listOf(source), 0))
            assertEquals(1, memory.save("library", "case-a", "A", "next_steps", "Read the order", emptyList(), 0))
            assertEquals(1, memory.save("library", "case-b", "B", "next_steps", "Read the report", emptyList(), 0))
            assertEquals(1, memory.save("other", "case-a", "C", "next_steps", "Different project", emptyList(), 0))
            assertNull(memory.save("library", "case-a", "A", "next_steps", "Stale write", emptyList(), 0))
            assertThrows(IllegalArgumentException::class.java) {
                memory.save("library", "case-a", "A", "evidence", "Missing record",
                    listOf(LegalCaseMemory.Source(999L, "p. 1")), 0)
            }
            assertThrows(IllegalArgumentException::class.java) {
                memory.save("other", "case-a", "C", "chronology", "Wrong project", listOf(source), 0)
            }

            val reloaded = LegalCaseMemory(second)
            assertEquals("Read the order", reloaded.read("library", "case-a", "next_steps").single().body)
            assertEquals(listOf(source), reloaded.read("library", "case-a", "chronology").single().sources)
            assertEquals("Read the report", reloaded.read("library", "case-b").single().body)
            assertEquals("Different project", reloaded.read("other", "case-a").single().body)
            assertEquals(2, reloaded.list(null, "case-a", 10, 0).size)
            first.deleteProject("library")
            assertTrue(reloaded.read("library", "case-a").isEmpty())
            assertEquals("Different project", reloaded.read("other", "case-a").single().body)
        } finally {
            first.db.close()
            second.db.close()
            context.deleteDatabase(name)
        }
    }
}
