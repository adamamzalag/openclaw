package ai.openclaw.app.ui

import ai.openclaw.app.chat.ChatController
import ai.openclaw.app.ui.sessions.SessionViewOptions
import android.view.inspector.WindowInspector
import androidx.activity.ComponentDialog
import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.TextLayoutResult
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.util.ReflectionHelpers
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1000dp-h1000dp-mdpi")
class SessionsLayoutAccessibilityTest : ThreadsScreenTestBase() {
  @Test
  @Config(sdk = [34], qualifiers = "w412dp-h915dp-mdpi")
  fun theFilterSheetHoldsOnlyStatusSortAndGroupingUnderHalfTheScreenAndSurvivesRestoration() =
    withThreads { restoration, model, _ ->
      composeRule.onNodeWithContentDescription("Filter and sort").performClick()
      composeRule.waitForIdle()
      val chips = composeRule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)).fetchSemanticsNodes()
      assertEquals(
        listOf("Active", "Current", "Snoozed", "Automations", "Archived", "Last updated (newest)", "Oldest first", "Folders", "None"),
        chips.map { it.config[SemanticsProperties.Text].single().text },
      )
      for (label in listOf("Status", "Sort", "Group by", "Reset", "Done")) composeRule.onNodeWithText(label).assertIsDisplayed()
      for (gone in listOf("Search threads", "Off", "On", "Layout", "Detailed", "Compact")) composeRule.onNodeWithText(gone).assertDoesNotExist()
      // The title sits below the handle, so allow for it: 11dp above and below a 4dp bar.
      val title = composeRule.onNodeWithText("Filter and sort").fetchSemanticsNode()
      val sheetHeight = 915f - title.positionOnScreen.y + 26f
      assertTrue("Sheet is $sheetHeight of 915", sheetHeight < 915f / 2)

      composeRule
        .onNodeWithText("Oldest first")
        .assertIsNotSelected()
        .performClick()
        .assertIsSelected()
      composeRule.onNodeWithText("Done").performClick()
      restoration.emulateSavedInstanceStateRestore()
      composeRule.waitForIdle()

      composeRule.onNodeWithContentDescription("Filter and sort, filters applied").assertIsDisplayed().performClick()
      composeRule.onNodeWithText("Oldest first").assertIsSelected()
      composeRule.runOnIdle { assertEquals(SessionViewOptions(newest = false), model.sessionViewOptions.value) }
    }

  @Test
  @Config(sdk = [34], qualifiers = "w360dp-h1000dp-mdpi")
  fun threadsOpenOnTheirSectionsWithoutAToolbar() =
    withThreads(showSidebarButton = true) { _, model, runtime ->
      rosterPublisher(model, runtime)(
        """{"key":"agent:main:node-screenshot","agentId":"main","label":"Calm chat","updatedAt":2},
          {"key":"agent:main:filed","agentId":"main","label":"Filed chat","updatedAt":3,"category":"Work"},
          {"key":"agent:main:pinned","agentId":"main","label":"Pinned chat","updatedAt":4,"pinned":true},
          {"key":"agent:main:busy","agentId":"main","label":"Busy chat","updatedAt":5,"status":"running","hasActiveRun":true},
          {"key":"agent:main:broken","agentId":"main","label":"Broken chat","updatedAt":6,"status":"failed","unread":true}""",
      )
      val order = listOf("Threads", "Needs you", "Broken chat", "Working", "Busy chat", "Pinned", "Pinned chat", "Work", "Filed chat", "Recent", "Calm chat")
      // "Working" also names the busy row's second line; the heading comes first.
      val tops = order.map { composeRule.onAllNodesWithText(it, useUnmergedTree = true).fetchSemanticsNodes().minOf { node -> node.boundsInRoot.top } }
      assertEquals(tops.sorted(), tops)

      for (gone in listOf("Search threads", "Sort: Newest first", "Layout: Detailed", "Active", "Archived")) composeRule.onNodeWithText(gone).assertDoesNotExist()
      composeRule.onNodeWithTag("threads-search").assertDoesNotExist()
      composeRule.onNodeWithTag("threads-status-filter").assertDoesNotExist()
      for (control in listOf("Show Sidebar", "Search threads", "New folder", "Filter and sort")) {
        val size =
          composeRule
            .onNodeWithContentDescription(control)
            .assertHasClickAction()
            .fetchSemanticsNode()
            .size
        assertTrue("$control target is $size", size.width >= 48 && size.height >= 48)
      }
      // No icon box or blank column before a title.
      for (title in listOf("Broken chat", "Busy chat", "Pinned chat", "Filed chat", "Calm chat")) {
        assertEquals(title, 20f, left(title), 0.5f)
      }
      composeRule.onNodeWithContentDescription("Folder actions: Work").assertHasClickAction()
    }

  @Test
  fun searchOpensFocusedAndClosingItClearsTheQuery() =
    withThreads { _, model, runtime ->
      rosterPublisher(model, runtime)("""{"key":"agent:main:node-screenshot","agentId":"main","label":"Calm chat","updatedAt":2}""")
      val closings =
        listOf<() -> Unit>(
          { composeRule.onNodeWithContentDescription("Close search").performClick() },
          {
            composeRule.runOnIdle {
              checkNotNull(WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { it.findViewTreeOnBackPressedDispatcherOwner() }).onBackPressedDispatcher.onBackPressed()
            }
          },
        )
      for (close in closings) {
        composeRule.onNodeWithContentDescription("Search threads").performClick()
        composeRule.onNodeWithTag("threads-search").assertIsFocused().performTextInput("zebra")
        composeRule.onNodeWithTag("threads-search").assertTextEquals("zebra")
        composeRule.onNodeWithText("Calm chat").assertDoesNotExist()
        close()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("threads-search").assertDoesNotExist()
        composeRule.onNodeWithText("Calm chat").assertIsDisplayed()
      }
      composeRule.onNodeWithContentDescription("Search threads").performClick()
      composeRule.onNodeWithText("zebra").assertDoesNotExist()
    }

  @Test
  fun aStatusFilterNamesItselfAndOneTapReturnsToActive() =
    withThreads { _, model, _ ->
      composeRule.runOnIdle { model.setSessionViewOptions(SessionViewOptions(status = SessionFilter.Snoozed, newest = false)) }
      composeRule.onNodeWithTag("threads-status-filter").assert(hasText("Snoozed")).performClick()
      composeRule.onNodeWithTag("threads-status-filter").assertDoesNotExist()
      composeRule.runOnIdle { assertEquals(SessionViewOptions(newest = false), model.sessionViewOptions.value) }
    }

  @Test
  @Config(sdk = [34], qualifiers = "w360dp-h640dp-mdpi")
  fun newChatFloatsClearOfTheLastThreadAndOpensAChat() {
    var opened = 0
    withThreads(onOpenChat = { opened++ }) { _, model, runtime ->
      val rows = (1..30).joinToString { """{"key":"agent:main:row-$it","agentId":"main","label":"Row $it","updatedAt":${1_000 - it}}""" }
      rosterPublisher(model, runtime)("""{"key":"agent:main:node-screenshot","agentId":"main","label":"Newest chat","updatedAt":2000},$rows""")
      val list = composeRule.onNode(hasScrollToNodeAction())
      val newChat = composeRule.onNodeWithTag("threads-new-chat").assertIsDisplayed().assert(hasText("New chat"))
      val button = newChat.fetchSemanticsNode().boundsInRoot
      assertTrue("New chat target is $button", button.width >= 48f && button.height >= 48f)

      list.performScrollToNode(hasText("Row 30"))
      list.performTouchInput { repeat(3) { swipeUp() } }
      composeRule.waitForIdle()
      val last = composeRule.onNode(hasText("Row 30") and hasClickAction()).fetchSemanticsNode().boundsInRoot
      assertTrue("The last row ends at ${last.bottom}, New chat starts at ${button.top}", last.bottom <= button.top)
      assertEquals("New chat stays put while the list scrolls", button, newChat.fetchSemanticsNode().boundsInRoot)

      newChat.performClick()
      composeRule.runOnIdle { assertEquals(1, opened) }
    }
  }

  @Test
  @Config(sdk = [34], qualifiers = "w360dp-h640dp-mdpi")
  fun aThreadThatStartsNeedingYouAppearsWithoutScrollingUp() =
    withThreads { _, model, runtime ->
      val rows = (1..30).joinToString { """{"key":"agent:main:row-$it","agentId":"main","label":"Row $it","updatedAt":${1_000 - it}}""" }
      val open = """{"key":"agent:main:node-screenshot","agentId":"main","label":"Newest chat","updatedAt":2000}"""
      val publish = rosterPublisher(model, runtime)
      publish("$open,$rows")
      publish("""$open,$rows,{"key":"agent:main:broken","agentId":"main","label":"Broken chat","updatedAt":1,"status":"failed","unread":true}""")
      composeRule.onNodeWithText("Needs you").assertIsDisplayed()
      composeRule.onNodeWithText("Broken chat").assertIsDisplayed()
    }

  @Test
  fun onlyParentsCarryAChevronAndItFoldsTheirChildren() =
    withThreads { _, model, runtime ->
      rosterPublisher(model, runtime)(
        """{"key":"agent:main:node-screenshot","agentId":"main","label":"Parent chat","updatedAt":9},
          {"key":"agent:main:child","agentId":"main","label":"Child helper","updatedAt":8,"parentSessionKey":"agent:main:node-screenshot","unread":true},
          {"key":"agent:main:plain","agentId":"main","label":"Plain chat","updatedAt":1}""",
      )
      assertEquals("Only the chevron indents a title", 24f, left("Parent chat") - left("Plain chat"), 0.5f)
      assertEquals("Children line up under their parent's title", left("Parent chat"), left("Child helper"), 0.5f)
      val chevron = composeRule.onNodeWithContentDescription("Collapse child sessions").assertHasClickAction()
      assertTrue(chevron.fetchSemanticsNode().size.let { it.width >= 48 && it.height >= 48 })
      val parent = composeRule.onNode(hasText("Parent chat") and hasClickAction())
      parent.assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription))
      chevron.performClick()
      composeRule.onNodeWithText("Child helper").assertDoesNotExist()
      // The folded parent speaks for the child it hides.
      parent.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Unread"))
      composeRule.onNodeWithContentDescription("Expand child sessions").performClick()
      composeRule.onNodeWithText("Child helper").assertIsDisplayed()
    }

  @Test
  fun holdingAThreadOpensTheSheetTalkBackAlsoOffers() {
    var opened = 0
    withThreads(onOpenChat = { opened++ }) { _, model, runtime ->
      rosterPublisher(model, runtime)(
        """{"key":"agent:main:node-screenshot","agentId":"main","label":"Calm chat","updatedAt":2,"sessionId":"calm-1"},
          {"key":"agent:main:other","agentId":"main","label":"Other chat","updatedAt":1,"sessionId":"other-1"}""",
      )

      fun row(title: String) = composeRule.onNode(hasText(title) and hasClickAction() and !hasAnyAncestor(isDialog()))

      fun actions(title: String) =
        row(title)
          .fetchSemanticsNode()
          .config
          .getOrNull(SemanticsActions.CustomActions)
          .orEmpty()
      row("Calm chat").performTouchInput { longClick() }
      composeRule.onNode(isDialog()).assertIsDisplayed()
      for (action in actions("Calm chat")) composeRule.onNode(hasText(action.label) and hasAnyAncestor(isDialog())).performScrollTo().assertIsDisplayed()
      val labels = actions("Calm chat").map { it.label }
      assertEquals(listOf("Snooze", "Mark as unread", "Rename…", "Move to folder", "Color", "Fork", "Archive"), labels - "Pin")

      // Colour is a second sheet in place of the first, never on top of it.
      composeRule.onNodeWithText("Color").performScrollTo().performClick()
      composeRule.onNode(isDialog()).assertIsDisplayed()
      composeRule.onNodeWithText("Archive").assertDoesNotExist()
      composeRule.onNodeWithText("Default").assertIsSelected()
      composeRule.onNodeWithText("Blue").assertIsNotSelected()
      composeRule.runOnIdle { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
      composeRule.onNode(isDialog()).assertDoesNotExist()

      composeRule.runOnIdle { assertTrue(actions("Other chat").single { it.label == "Rename…" }.action()) }
      composeRule.onNode(hasText("Other chat") and hasSetTextAction()).assertIsDisplayed()
      assertEquals("Neither route opens the thread", 0, opened)
    }
  }

  @Test
  fun touchedThreadsStayPutUntilTheListIsReleased() =
    withThreads { _, model, runtime ->
      val before =
        """{"key":"agent:main:node-screenshot","agentId":"main","label":"Calm chat","updatedAt":9},
          {"key":"agent:main:first","agentId":"main","label":"First helper","updatedAt":8,"parentSessionKey":"agent:main:node-screenshot"},
          {"key":"agent:main:second","agentId":"main","label":"Second helper","updatedAt":7,"parentSessionKey":"agent:main:node-screenshot"},
          {"key":"agent:main:failing","agentId":"main","label":"Failing chat","updatedAt":1,"status":"done"}"""
      val after =
        """{"key":"agent:main:urgent","agentId":"main","label":"Urgent chat","updatedAt":30,"status":"failed","unread":true},
          {"key":"agent:main:second","agentId":"main","label":"Second helper","updatedAt":20,"parentSessionKey":"agent:main:node-screenshot"},
          {"key":"agent:main:node-screenshot","agentId":"main","label":"Calm chat","updatedAt":9},
          {"key":"agent:main:first","agentId":"main","label":"First helper","updatedAt":8,"parentSessionKey":"agent:main:node-screenshot"},
          {"key":"agent:main:failing","agentId":"main","label":"Failing chat","updatedAt":1,"status":"failed","unread":true}"""
      val publish = rosterPublisher(model, runtime)

      fun top(label: String): Float =
        composeRule
          .onNodeWithText(label)
          .assertIsDisplayed()
          .fetchSemanticsNode()
          .positionInRoot.y
      val labels = listOf("Calm chat", "First helper", "Second helper", "Failing chat")
      for (release in listOf<TouchInjectionScope.() -> Unit>({ up() }, { cancel() })) {
        publish(before)
        composeRule.onNodeWithText("Needs you").assertDoesNotExist()
        val shown = labels.map(::top)
        assertEquals(shown.sorted(), shown)
        // Empty space in the list, so releasing opens nothing.
        composeRule.onRoot().performTouchInput { down(Offset(centerX, height - 20f)) }
        publish(after)
        assertEquals("Rows must not move under the finger", shown, labels.map(::top))
        composeRule.onNodeWithText("Needs you").assertDoesNotExist()
        composeRule.onNodeWithText("Urgent chat").assertDoesNotExist()
        composeRule.onRoot().performTouchInput(release)
        val settled = listOf("Needs you", "Urgent chat", "Failing chat", "Calm chat", "Second helper", "First helper").map(::top)
        assertEquals(settled.sorted(), settled)
      }
    }

  @Test
  fun theLastThreadStaysUntilTheListIsReleased() =
    withThreads { _, model, runtime ->
      // The open chat is always on the roster; snoozed, it is never listed here.
      val snoozed = """{"key":"agent:main:node-screenshot","agentId":"main","label":"Open chat","updatedAt":2,"snoozedUntil":${Long.MAX_VALUE / 2}}"""
      val last = """{"key":"agent:main:last","agentId":"main","label":"Last chat","updatedAt":1}"""
      val publish = rosterPublisher(model, runtime)
      for (release in listOf<TouchInjectionScope.() -> Unit>({ up() }, { cancel() })) {
        publish("$snoozed,$last")
        composeRule.onNodeWithText("Open chat").assertDoesNotExist()
        val row = composeRule.onNodeWithText("Last chat").assertIsDisplayed()
        val position = row.fetchSemanticsNode().positionInRoot
        composeRule.onRoot().performTouchInput { down(Offset(centerX, height - 20f)) }
        publish(snoozed)
        assertEquals(position, row.assertIsDisplayed().fetchSemanticsNode().positionInRoot)
        composeRule.onNodeWithText("No threads yet").assertDoesNotExist()
        composeRule.onRoot().performTouchInput(release)
        composeRule.onNodeWithText("No threads yet").assertIsDisplayed()
        row.assertDoesNotExist()
      }
      // An empty list has nothing to hold still, so a thread arriving under a touch shows at once.
      composeRule.onRoot().performTouchInput { down(Offset(centerX, height - 20f)) }
      publish("$snoozed,$last")
      composeRule.onNodeWithText("Last chat").assertIsDisplayed()
      composeRule.onRoot().performTouchInput { cancel() }
    }

  @Test
  fun heldThreadsDoNotOutliveTheirConnectionOrAgent() =
    withThreads { _, model, runtime ->
      val snoozed = """{"key":"agent:main:node-screenshot","agentId":"main","label":"Open chat","updatedAt":2,"snoozedUntil":${Long.MAX_VALUE / 2}}"""
      val last = """{"key":"agent:main:last","agentId":"main","label":"Last chat","updatedAt":1}"""
      val publish = rosterPublisher(model, runtime)
      val epoch = ReflectionHelpers.getField<MutableStateFlow<Long>>(runtime, "gatewayMethodsEpoch")
      val agent = ReflectionHelpers.getField<MutableStateFlow<String?>>(ReflectionHelpers.getField<ChatController>(runtime, "chat"), "_sessionOwnerAgentId")
      val originalAgent = agent.value
      for (change in listOf<() -> Unit>({ epoch.value += 1 }, { agent.value = "other" })) {
        publish("$snoozed,$last")
        composeRule.onRoot().performTouchInput { down(Offset(centerX, height - 20f)) }
        publish(snoozed)
        composeRule.onNodeWithText("Last chat").assertIsDisplayed()
        // Same Gateway and still touching: only the owner changes.
        composeRule.runOnIdle(change)
        composeRule.onNodeWithText("Last chat").assertDoesNotExist()
        composeRule.onRoot().performTouchInput { up() }
        composeRule.runOnIdle { agent.value = originalAgent }
      }
    }

  @Test
  fun filteredListsAlsoHoldRowGeometryWhileTouched() =
    withThreads { _, model, runtime ->
      val publish = rosterPublisher(model, runtime)
      // System rows have one line at rest: one turning failed above a touched row gains a line and must not shift it.
      composeRule.runOnIdle {
        model.setSessionViewOptions(SessionViewOptions(status = SessionFilter.Automations))
      }
      val open = """{"key":"agent:main:node-screenshot","agentId":"main","label":"Open chat","updatedAt":3}"""
      val systemTop = """{"key":"agent:main:nightly","createdActor":{"type":"system"},"agentId":"main","label":"Nightly sync","updatedAt":2}"""
      val systemBottom = """{"key":"agent:main:weekly","createdActor":{"type":"system"},"agentId":"main","label":"Weekly report","updatedAt":1}"""
      publish("$open,$systemTop,$systemBottom")
      val bottomBefore =
        composeRule
          .onNodeWithText("Weekly report")
          .assertIsDisplayed()
          .fetchSemanticsNode()
          .boundsInRoot
      composeRule.onRoot().performTouchInput { down(Offset(centerX, bottomBefore.center.y)) }
      publish(
        """$open,{"key":"agent:main:nightly","createdActor":{"type":"system"},"agentId":"main","label":"Nightly sync","updatedAt":2,"status":"failed","unread":true},$systemBottom""",
      )
      composeRule.waitUntil {
        composeRule.runOnIdle {
          model.chatSessions.value
            .firstOrNull { it.key == "agent:main:nightly" }
            ?.status == "failed"
        }
      }
      assertEquals(
        "Automations row above the finger must not shift the touched row",
        bottomBefore,
        composeRule
          .onNodeWithText("Weekly report")
          .assertIsDisplayed()
          .fetchSemanticsNode()
          .boundsInRoot,
      )
      composeRule.onRoot().performTouchInput { cancel() }
      composeRule.onNodeWithText("Failed").assertIsDisplayed()
      val bottomAfter =
        composeRule
          .onNodeWithText("Weekly report")
          .assertIsDisplayed()
          .fetchSemanticsNode()
          .boundsInRoot
      assertTrue(
        "Releasing lets the failed row above expand from $bottomBefore to $bottomAfter",
        bottomAfter.top > bottomBefore.top,
      )

      // Snoozed list: a thread waking up mid-gesture stays put until release, then disappears cleanly.
      composeRule.runOnIdle {
        model.setSessionViewOptions(SessionViewOptions(status = SessionFilter.Snoozed))
      }
      val future = Long.MAX_VALUE / 2
      val waking = """{"key":"agent:main:waking","agentId":"main","label":"Waking chat","updatedAt":2,"snoozedUntil":$future}"""
      val stillSnoozed = """{"key":"agent:main:asleep","agentId":"main","label":"Still snoozed","updatedAt":1,"snoozedUntil":$future}"""
      publish("$open,$waking,$stillSnoozed")
      val asleepBefore =
        composeRule
          .onNodeWithText("Still snoozed")
          .assertIsDisplayed()
          .fetchSemanticsNode()
          .boundsInRoot
      composeRule.onRoot().performTouchInput { down(Offset(centerX, asleepBefore.center.y)) }
      publish("""$open,{"key":"agent:main:waking","agentId":"main","label":"Waking chat","updatedAt":2},$stillSnoozed""")
      composeRule.waitUntil {
        composeRule.runOnIdle {
          model.chatSessions.value
            .firstOrNull { it.key == "agent:main:waking" }
            ?.snoozedUntil == null
        }
      }
      composeRule.onNodeWithText("Waking chat").assertIsDisplayed()
      assertEquals(
        "Snoozed thread waking mid-gesture must not shift the touched row",
        asleepBefore,
        composeRule
          .onNodeWithText("Still snoozed")
          .assertIsDisplayed()
          .fetchSemanticsNode()
          .boundsInRoot,
      )
      composeRule.onRoot().performTouchInput { cancel() }
      composeRule.onNodeWithText("Waking chat").assertDoesNotExist()
      composeRule.onNodeWithText("Still snoozed").assertIsDisplayed()
    }

  @Test
  fun groupingByNoneStaysFlatAndStillHoldsWhileTouched() =
    withThreads { _, model, runtime ->
      val publish = rosterPublisher(model, runtime)
      composeRule.runOnIdle { model.setSessionViewOptions(SessionViewOptions(folders = false)) }
      publish(
        """{"key":"agent:main:node-screenshot","agentId":"main","label":"Calm chat","updatedAt":2,"category":"Work"},
          {"key":"agent:main:other","agentId":"main","label":"Other chat","updatedAt":1,"status":"failed","unread":true}""",
      )

      fun top(label: String): Float =
        composeRule
          .onNodeWithText(label)
          .assertIsDisplayed()
          .fetchSemanticsNode()
          .positionInRoot.y
      composeRule.onNodeWithText("Needs you").assertDoesNotExist()
      composeRule.onNodeWithText("Work").assertDoesNotExist()
      val shown = listOf("Calm chat", "Other chat").map(::top)
      assertEquals(shown.sorted(), shown)
      composeRule.onRoot().performTouchInput { down(Offset(centerX, height - 20f)) }
      publish(
        """{"key":"agent:main:other","agentId":"main","label":"Other chat","updatedAt":9},
          {"key":"agent:main:node-screenshot","agentId":"main","label":"Calm chat","updatedAt":2,"category":"Work"}""",
      )
      assertEquals(shown, listOf("Calm chat", "Other chat").map(::top))
      composeRule.onRoot().performTouchInput { up() }
      val settled = listOf("Other chat", "Calm chat").map(::top)
      assertEquals(settled.sorted(), settled)
    }

  @Test
  @Config(sdk = [34], qualifiers = "w412dp-h915dp-mdpi")
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  fun aFolderMenuKeepsItsFullTargetOverATightHeading() {
    var opened = 0
    withThreads(onOpenChat = { opened++ }) { _, model, runtime ->
      rosterPublisher(model, runtime)(
        """{"key":"agent:main:node-screenshot","agentId":"main","label":"Filed chat","updatedAt":3,"category":"Work"},
          {"key":"agent:main:second","agentId":"main","label":"Second chat","updatedAt":2,"category":"Work"},
          {"key":"agent:main:third","agentId":"main","label":"Third chat","updatedAt":1,"status":"running","hasActiveRun":true}""",
      )
      composeRule.waitForIdle()
      val menu = composeRule.onNodeWithContentDescription("Folder actions: Work").assertIsDisplayed()
      val target = menu.fetchSemanticsNode().touchBoundsInRoot
      assertTrue("The menu target is $target", target.width >= 48f && target.height >= 48f)
      val row = composeRule.onNode(hasText("Filed chat") and hasClickAction()).fetchSemanticsNode().boundsInRoot
      assertTrue("The heading stays tighter than its menu", row.top < target.bottom)
      // The strip where the two meet belongs to the menu, not to the chat under it.
      composeRule.onRoot().performTouchInput { click(Offset(target.center.x, (row.top + target.bottom) / 2)) }
      composeRule.onNodeWithText("New chat in folder").assertIsDisplayed()
      composeRule.runOnIdle { assertEquals(0, opened) }
    }
  }

  @Test
  fun aThreadKeyedSearchCoexistsWithTheSearchField() =
    withThreads { _, model, runtime ->
      rosterPublisher(model, runtime)(
        """{"key":"agent:main:node-screenshot","agentId":"main","label":"Calm chat","updatedAt":2},
          {"key":"search","agentId":"main","label":"Oddly keyed chat","updatedAt":1}""",
      )
      composeRule.onNodeWithText("Oddly keyed chat").assertIsDisplayed()
      composeRule.onNodeWithContentDescription("Search threads").performClick()
      composeRule.onNodeWithTag("threads-search").assertIsDisplayed()
      composeRule.onNodeWithText("Oddly keyed chat").assertIsDisplayed()
    }

  @Test
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  fun rowsThatGrowAboveTheFingerWaitForRelease() = verifyGrowingRowsWaitForRelease(fontScale = 1f)

  @Test
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  fun rowsThatGrowAboveTheFingerWaitForReleaseAtTwiceTheTextSize() = verifyGrowingRowsWaitForRelease(fontScale = 2f)

  private fun verifyGrowingRowsWaitForRelease(fontScale: Float) {
    var opened = 0
    withThreads(onOpenChat = { opened++ }, fontScale = fontScale) { _, model, runtime ->
      fun roster(
        starting: String = "",
        failing: String = "",
      ) = """{"key":"agent:main:starting","agentId":"main","label":"Starting chat","updatedAt":9$starting},
          {"key":"agent:main:failing","agentId":"main","label":"Failing chat","updatedAt":8$failing},
          {"key":"agent:main:asking","agentId":"main","label":"Asking chat","updatedAt":7},
          {"key":"agent:main:touched","agentId":"main","label":"Touched chat","updatedAt":6},
          {"key":"agent:main:node-screenshot","agentId":"main","label":"Below chat","updatedAt":5}"""

      fun bounds(label: String) = composeRule.onNode(hasText(label) and hasClickAction()).fetchSemanticsNode().boundsInRoot
      val labels = listOf("Starting chat", "Failing chat", "Asking chat", "Touched chat", "Below chat")
      val publish = rosterPublisher(model, runtime)
      publish(roster())
      val shown = labels.map(::bounds)
      assertEquals(shown.sortedBy { it.top }, shown)

      composeRule.onNode(hasText("Touched chat") and hasClickAction()).performTouchInput { down(center) }
      publish(roster(starting = ""","status":"running","hasActiveRun":true""", failing = ""","status":"failed","unread":true"""))
      assertEquals("A new run or failure must not move the touched row", shown, labels.map(::bounds))
      askIn(runtime, "agent:main:asking")
      assertEquals("A new question must not move the touched row", shown, labels.map(::bounds))
      for (update in listOf("Working", "Failed", "Waiting for answer", "Needs you")) composeRule.onNodeWithText(update).assertDoesNotExist()

      composeRule.onNode(hasText("Touched chat") and hasClickAction()).performTouchInput { cancel() }
      composeRule.onNodeWithText("Needs you").assertIsDisplayed()
      // Plain work only adds a spinner; a failure and a question each say why on a second line.
      composeRule
        .onNode(hasText("Starting chat") and hasClickAction())
        .assertIsDisplayed()
        .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Working"))
      for ((label, update) in listOf("Failing chat" to "Failed", "Asking chat" to "Waiting for answer")) {
        composeRule.onNode(hasText(label) and hasText(update) and hasClickAction()).assertIsDisplayed()
        assertTrue("$label gains its second line on release", bounds(label).height > shown.first().height)
      }
      val settled = listOf("Failing chat", "Asking chat", "Starting chat", "Touched chat", "Below chat").map { bounds(it).top }
      assertEquals(settled.sorted(), settled)

      // A tap that spans an update still opens the row it landed on.
      composeRule.onNode(hasText("Touched chat") and hasClickAction()).performTouchInput { down(center) }
      publish(roster())
      composeRule.onNode(hasText("Touched chat") and hasClickAction()).performTouchInput { up() }
      composeRule.runOnIdle {
        assertEquals(1, opened)
        assertEquals("agent:main:touched", model.chatSessionKey.value)
      }
    }
  }

  @Test
  @Config(sdk = [34], qualifiers = "w640dp-h360dp-mdpi")
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  fun retryStaysWholeAndReachableInAShortWindowWithLargeText() =
    withThreads(fontScale = 2f) { _, model, runtime ->
      val controller = ReflectionHelpers.getField<ChatController>(runtime, "chat")
      val original = ReflectionHelpers.getField<suspend (String, String, String?) -> String>(controller, "requestGatewayForGateway")
      val offline = AtomicBoolean(true)
      val request: suspend (String, String, String?) -> String = { gateway, method, params ->
        when {
          method != "sessions.list" || params?.contains("\"archived\":true") != true -> original(gateway, method, params)
          offline.get() -> error("offline")
          else -> """{"sessions":[{"key":"agent:main:old","agentId":"main","label":"Recovered chat","updatedAt":1,"archived":true}]}"""
        }
      }
      ReflectionHelpers.setField(controller, "requestGatewayForGateway", request)
      composeRule.runOnIdle { model.setSessionViewOptions(SessionViewOptions(status = SessionFilter.Archived)) }
      composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText("Threads unavailable").fetchSemanticsNodes().isNotEmpty() }

      offline.set(false)
      useRecoveryAction("Retry", explanation = listOf("Threads unavailable", "Check the Gateway connection and try again."))
      composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText("Recovered chat").fetchSemanticsNodes().isNotEmpty() }
    }

  @Test
  @Config(sdk = [34], qualifiers = "w640dp-h360dp-mdpi")
  @GraphicsMode(GraphicsMode.Mode.NATIVE)
  fun resetFiltersStaysWholeAndReachableInAShortWindowWithLargeText() =
    withThreads(fontScale = 2f) { _, model, _ ->
      composeRule.runOnIdle { model.setSessionViewOptions(SessionViewOptions(status = SessionFilter.Snoozed)) }
      useRecoveryAction("Reset filters", explanation = listOf("No snoozed threads", "Snoozed threads will show up here."))
      composeRule.runOnIdle { assertEquals(SessionViewOptions(), model.sessionViewOptions.value) }
    }

  /** Scrolls to an empty state's action as a person would, checks nothing in the panel is cut off, then taps it. */
  private fun useRecoveryAction(
    label: String,
    explanation: List<String>,
  ) {
    for (text in explanation + label) {
      val layouts = mutableListOf<TextLayoutResult>()
      composeRule.onNodeWithText(text, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
      assertFalse("$text is cut off", layouts.single().didOverflowHeight)
      assertEquals(
        2f,
        layouts
          .single()
          .layoutInput.density.fontScale,
        0f,
      )
    }
    composeRule.onNode(hasScrollToNodeAction()).performTouchInput { repeat(3) { swipeUp() } }
    composeRule.waitForIdle()
    val action = composeRule.onNode(hasText(label) and hasClickAction()).assertIsDisplayed()
    val node = action.fetchSemanticsNode()
    val visible = node.boundsInRoot
    assertTrue("$label target is ${node.size}", node.size.width >= 48 && node.size.height >= 48)
    assertEquals("$label is fully inside the window", node.size.height.toFloat(), visible.height, 0.5f)
    val newChat = composeRule.onNodeWithTag("threads-new-chat").fetchSemanticsNode().boundsInRoot
    assertTrue("$label ends at ${visible.bottom}, New chat starts at ${newChat.top}", visible.bottom <= newChat.top)
    action.performClick()
  }

  private fun left(title: String): Float =
    composeRule
      .onNodeWithText(title, useUnmergedTree = true)
      .fetchSemanticsNode()
      .boundsInRoot.left
}
