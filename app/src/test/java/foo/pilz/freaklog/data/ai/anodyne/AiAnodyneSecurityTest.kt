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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
}
