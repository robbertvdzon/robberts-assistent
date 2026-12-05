package nl.vdzon.robbertsassistent.mcp

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import nl.vdzon.robbertsassistent.nutrition.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.mockito.Mockito.*
import java.time.Instant
import java.time.LocalDate

class HealthMcpTest {
    private inline fun <reified T> fake(): T = mock(T::class.java)
    private val mapper = jacksonObjectMapper()
    @Test fun `maaltijdlezing wijzigt geen vastgelopen analyse`() {
        val repo = fake<MealRepository>()
        val at = Instant.parse("2026-12-05T08:00:00Z")
        val meal = Meal(id="meal",eatenAt=at,createdAt=at,updatedAt=at,status=MealStatus.ANALYSEREN)
        val day = LocalDate.parse("2026-12-05")
        `when`(repo.findById("meal")).thenReturn(meal)
        `when`(repo.findBetween(day.atStartOfDay(MealService.ZONE).toInstant(),day.plusDays(1).atStartOfDay(MealService.ZONE).toInstant())).thenReturn(listOf(meal))
        val service = MealService(repo,fake(),fake(),fake(),fake(),fake())
        try {
            assertEquals(MealStatus.ANALYSEREN,service.snapshot("meal").status)
            assertEquals(MealStatus.ANALYSEREN,service.daySnapshot(day).meals.single().status)
            verify(repo).findById("meal")
            verify(repo).findBetween(day.atStartOfDay(MealService.ZONE).toInstant(),day.plusDays(1).atStartOfDay(MealService.ZONE).toInstant())
            verifyNoMoreInteractions(repo)
        } finally { service.shutdown() }
    }
    @Test fun `gezondheidsmutaties vereisen waarden binnen schaal en expliciete opdrachtid`() {
        val tools = McpTools(listOf(HealthMcpTools(mapper,fake(),fake(),fake(),fake(),McpPhotoFiles())),mapper)
        tools.actions.forEach { action -> if(action.write) assertFalse(tools.validate(action,mapper.createObjectNode()),action.name) }
        val checkin = tools.find("checkin_record_at")!!
        assertTrue(tools.validate(checkin,mapper.readTree("""{"requestId":"feeling-one","hunger":0,"energy":5}""")))
        for(args in listOf("""{"requestId":"empty"}""","""{"requestId":"wrong","hunger":5}""","""{"requestId":"wrong","energy":0}""")) {
            assertFalse(tools.validate(checkin,mapper.readTree(args)))
        }
        val confirm = tools.find("nutrition_meal_confirm")!!
        assertFalse(tools.validate(confirm,mapper.readTree("""{"requestId":"bad","id":"meal","items":[{"name":"Product","grams":-1,"kcal":100}]}""")))
    }
}
