package foo.pilz.freaklog.data.ai.anodyne

import foo.pilz.freaklog.data.substances.repositories.SubstanceRepository
import foo.pilz.freaklog.ui.tabs.settings.combinations.UserPreferences
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AiAnodyneSecurityTest {
  @Test
  fun freeformPrivateTextCannotBecomeAWikiRequest() = runTest {
    val client = mockk<AnodyneWikiClient>()
    val prefs =
        mockk<UserPreferences> {
          every { aiAnodyneEnabledFlow } returns flowOf(true)
          every { anodyneBaseUrlFlow } returns flowOf("https://anodyne.wiki")
          every { anodyneUsernameFlow } returns flowOf("")
        }
    coEvery { client.resolveUsername(any(), any()) } returns null
    val substances = mockk<SubstanceRepository> { every { getAllSubstances() } returns emptyList() }
    val tools = AiAnodyneTools(client, prefs, substances)
    listOf("search_anodyne_wiki" to "query", "lookup_anodyne_wiki" to "substance").forEach {
        (tool, param) ->
      val result = tools.execute(tool, mapOf(param to "My private journal at home"))!!
      assertEquals("error", result.getString("status"))
    }
    listOf("My private journal at home", "../secret", "foo/bar").forEach { badUser ->
      val result = tools.execute("lookup_anodyne_user_page", mapOf("username" to badUser))!!
      assertEquals("error", result.getString("status"))
    }
    coVerify(exactly = 0) { client.search(any(), any(), any()) }
    coVerify(exactly = 0) { client.substance(any(), any()) }
    coVerify(exactly = 0) { client.userPage(any(), any()) }
    assertNotNull(tools.approvedPublicName("MDMA"))
    assertNull(tools.approvedPublicName("MDMA/private-secret"))
  }

  @Test
  fun lookupUserPageSupportsLinkedUsernameAndFilteredOtherPublicUsers() = runTest {
    val client = mockk<AnodyneWikiClient>()
    val prefs =
        mockk<UserPreferences> {
          every { aiAnodyneEnabledFlow } returns flowOf(true)
          every { anodyneBaseUrlFlow } returns flowOf("https://anodyne.wiki")
          every { anodyneUsernameFlow } returns flowOf("linkeduser")
        }
    val samplePage =
        JSONObject()
            .put("username", "linkeduser")
            .put(
                "substances",
                JSONArray()
                    .put(JSONObject().put("name", "Caffeine"))
                    .put(
                        JSONObject()
                            .put("name", "3,4-Methylenedioxymethamphetamine")
                            .put("effects", JSONArray(listOf("euphoria")))
                    ),
            )
    coEvery { client.userPage("https://anodyne.wiki/api", "linkeduser") } returns samplePage
    coEvery { client.resolveUsername("https://anodyne.wiki/api", "alice") } returns "Alice"
    coEvery { client.userPage("https://anodyne.wiki/api", "Alice") } returns
        JSONObject(samplePage.toString()).put("username", "Alice")

    val substances = mockk<SubstanceRepository> { every { getAllSubstances() } returns emptyList() }
    val tools = AiAnodyneTools(client, prefs, substances)

    val linkedResult = tools.execute("lookup_anodyne_user_page", emptyMap())!!
    assertEquals("success", linkedResult.getString("status"))
    assertEquals(true, linkedResult.getBoolean("is_linked_user"))
    assertEquals("https://anodyne.wiki/user/linkeduser", linkedResult.getString("url"))
    assertEquals(2, linkedResult.getInt("total_substances"))

    val filteredOther =
        tools.execute(
            "lookup_anodyne_user_page",
            mapOf("username" to "alice", "substance" to "MDMA"),
        )!!
    assertEquals("success", filteredOther.getString("status"))
    assertEquals(false, filteredOther.getBoolean("is_linked_user"))
    assertEquals(1, filteredOther.getInt("matched_substances"))
    assertEquals(
        "3,4-Methylenedioxymethamphetamine",
        filteredOther.getJSONArray("substances").getJSONObject(0).getString("name"),
    )
  }

  @Test
  fun lookupUserPageSupportsPaginationUncappedNamesCommaFiltersAndFullTextQuery() = runTest {
    val client = mockk<AnodyneWikiClient>()
    val prefs =
        mockk<UserPreferences> {
          every { aiAnodyneEnabledFlow } returns flowOf(true)
          every { anodyneBaseUrlFlow } returns flowOf("https://anodyne.wiki")
          every { anodyneUsernameFlow } returns flowOf("pilz")
        }
    val allSubs = JSONArray()
    repeat(210) { i ->
      val entry = JSONObject().put("name", "Sub$i")
      if (i == 180) {
        entry.put("notes", JSONArray(listOf("unexpected tremor in hands")))
      }
      allSubs.put(entry)
    }
    allSubs.put(JSONObject().put("name", "3,4-Methylenedioxymethamphetamine"))
    allSubs.put(JSONObject().put("name", "Ketamine"))
    val fullPage =
        JSONObject()
            .put("username", "pilz")
            .put(
                "profile",
                JSONObject()
                    .put(
                        "Psyche",
                        JSONObject().put("Interests", JSONArray(listOf("pharmacology"))),
                    ),
            )
            .put("substances", allSubs)
    coEvery { client.userPage("https://anodyne.wiki/api", "pilz") } returns fullPage
    val substances = mockk<SubstanceRepository> { every { getAllSubstances() } returns emptyList() }
    val tools = AiAnodyneTools(client, prefs, substances)

    val page1 = tools.execute("lookup_anodyne_user_page", mapOf("offset" to 0, "limit" to 25))!!
    assertEquals(212, page1.getInt("total_substances"))
    assertEquals(212, page1.getJSONArray("substance_names").length())
    assertTrue(page1.has("profile"))
    assertEquals(25, page1.getInt("returned_substances"))
    assertTrue(page1.getBoolean("has_more"))
    assertEquals(25, page1.getInt("next_offset"))

    val page2 = tools.execute("lookup_anodyne_user_page", mapOf("offset" to 200, "limit" to 25))!!
    assertFalse(page2.has("profile"))
    assertFalse(page2.has("substance_names"))
    assertEquals(12, page2.getInt("returned_substances"))
    assertFalse(page2.getBoolean("has_more"))

    val multi = tools.execute("lookup_anodyne_user_page", mapOf("substance" to "MDMA, Ketamine"))!!
    assertEquals(2, multi.getInt("matched_substances"))

    val queryHit = tools.execute("lookup_anodyne_user_page", mapOf("query" to "tremor"))!!
    assertEquals(1, queryHit.getInt("matched_substances"))
    assertEquals(
        "Sub180",
        queryHit.getJSONArray("substances").getJSONObject(0).getString("name"),
    )

    // Only one username lookup per call — filter strings never leave the device.
    coVerify(exactly = 0) { client.resolveUsername(any(), any()) }
    coVerify(exactly = 0) { client.search(any(), any(), any()) }
  }
}
