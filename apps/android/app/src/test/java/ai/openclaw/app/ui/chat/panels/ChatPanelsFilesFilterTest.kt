package ai.openclaw.app.ui.chat.panels

import ai.openclaw.app.chat.ChatFileActivity
import ai.openclaw.app.chat.ChatFileChange
import ai.openclaw.app.chat.ChatPanelFile
import ai.openclaw.app.chat.ChatPanelFiles
import ai.openclaw.app.chat.SessionDiffFile
import ai.openclaw.app.chat.SessionDiffSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatPanelsFilesFilterTest {
  private val overview =
    ChatPanelFiles(
      root = "/work",
      touched =
        listOf(
          ChatPanelFile("docs/plan.md", "plan.md", activity = ChatFileActivity.Read),
          ChatPanelFile("src/App.kt", "App.kt", activity = ChatFileActivity.Written),
          ChatPanelFile("src/Both.kt", "Both.kt", activity = ChatFileActivity.ReadAndWritten),
        ),
      entries = listOf(ChatPanelFile("README.md", "README.md"), ChatPanelFile("src", "src", directory = true)),
    )
  private val diff =
    SessionDiffSnapshot(
      sessionKey = "main",
      files = listOf(change("src/App.kt", "modified"), change("gen/out.txt", "added"), change("old.txt", "deleted")),
      additions = 3,
      deletions = 1,
      root = "/work",
    )

  private fun change(
    path: String,
    status: String,
  ) = SessionDiffFile(path, status, additions = 1, deletions = 0)

  private fun view(
    filter: ChatFilesFilter,
    query: String = "",
    changes: SessionDiffSnapshot? = diff,
  ) = chatFilesView(overview, overview, changes, filter, query)

  private fun List<ChatPanelFile>.paths() = map { it.path }

  @Test
  fun allShowsTheChatsFilesThenTheWorkspaceWithFoldersFirst() {
    val all = view(ChatFilesFilter.All)
    assertEquals(listOf("docs/plan.md", "gen/out.txt", "old.txt", "src/App.kt", "src/Both.kt"), all.touched.paths())
    assertEquals(listOf("src", "README.md"), all.workspace.paths())
  }

  @Test
  fun filtersSeparateReadWrittenAndChanged() {
    assertEquals(listOf("docs/plan.md", "src/Both.kt"), view(ChatFilesFilter.Read).touched.paths())
    assertEquals(listOf("src/App.kt", "src/Both.kt"), view(ChatFilesFilter.Written).touched.paths())
    assertEquals(listOf("gen/out.txt", "old.txt", "src/App.kt", "src/Both.kt"), view(ChatFilesFilter.Changed).touched.paths())
    ChatFilesFilter.entries.drop(1).forEach { assertTrue(view(it).workspace.isEmpty()) }
  }

  @Test
  fun changedStillWorksWithoutACheckout() {
    assertEquals(listOf("src/App.kt", "src/Both.kt"), view(ChatFilesFilter.Changed, changes = null).touched.paths())
  }

  @Test
  fun searchIgnoresCaseAndLooksAtTheWholePath() {
    assertEquals(listOf("src/App.kt"), view(ChatFilesFilter.All, " app ").touched.paths())
    assertEquals(listOf("docs/plan.md"), view(ChatFilesFilter.All, "DOCS/").touched.paths())
    assertEquals(listOf("README.md"), view(ChatFilesFilter.All, "readme").workspace.paths())
    assertTrue(view(ChatFilesFilter.Read, "App").empty)
  }

  @Test
  fun aFolderListsOnlyItself() {
    val page = ChatPanelFiles(root = "/work", entries = listOf(ChatPanelFile("src/App.kt", "App.kt"), ChatPanelFile("src/Util.kt", "Util.kt")))
    val folder = chatFilesView(overview, page, diff, ChatFilesFilter.All, "", inFolder = true)
    assertTrue(folder.touched.isEmpty())
    assertEquals(listOf("src/App.kt", "src/Util.kt"), folder.workspace.paths())
    assertEquals("A listed file keeps what the chat did to it", ChatFileChange.Modified, folder.workspace.first().change)
    assertTrue(folder.workspace.first().written)
  }

  @Test
  fun badgesSayWhatHappenedAndADeletedFileDoesNotOpen() {
    val changed = view(ChatFilesFilter.Changed).touched.associateBy { it.path }
    assertEquals(listOf("Modified", "Written"), fileBadges(changed.getValue("src/App.kt")))
    assertEquals(listOf("Added"), fileBadges(changed.getValue("gen/out.txt")))
    assertEquals(listOf("Read", "Written"), fileBadges(changed.getValue("src/Both.kt")))
    assertEquals(listOf("Deleted"), fileBadges(changed.getValue("old.txt")))
    assertFalse(changed.getValue("old.txt").openable)
    assertEquals(listOf("Missing"), fileBadges(ChatPanelFile("x", "x", missing = true)))
  }

  @Test
  fun changedPathsAreNamedFromTheListedFolder() {
    assertEquals("a.kt", changedFilePath("a.kt", "/work", "/work/"))
    assertEquals("repo/a.kt", changedFilePath("a.kt", "/work/repo", "/work"))
    assertEquals("a.kt", changedFilePath("app/a.kt", "/work", "/work/app"))
    assertNull("Outside the listed folder", changedFilePath("lib/a.kt", "/work", "/work/app"))
    assertNull(changedFilePath("a.kt", "/work", "/workshop"))
    assertEquals("a.kt", changedFilePath("a.kt", null, "/work"))
  }
}
