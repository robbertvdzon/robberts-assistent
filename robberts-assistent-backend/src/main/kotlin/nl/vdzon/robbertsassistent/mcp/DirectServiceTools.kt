package nl.vdzon.robbertsassistent.mcp

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import nl.vdzon.robbertsassistent.assistant.ai.*
import org.springframework.ai.support.ToolCallbacks
import org.springframework.stereotype.Component
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty

/** Hergebruikt de gewone servicefuncties achter @Tool, zonder ChatClient of AI-beurt. */
@Component
@ConditionalOnProperty(name = ["RA_MCP_ENABLED"], havingValue = "true")
class DirectServiceTools(
    private val mapper: ObjectMapper,
    private val secrets: nl.vdzon.robbertsassistent.config.AppSecrets,
    nutrition: NutritionTools, diary: DiaryTools,
    calendar: CalendarTools, docs: DocsTools, watches: WatchTools, mower: AutomowerTools,
    push: PushTools, wind: WindTools, weather: WeatherTools, tide: TideTools,
    air: AirQualityTools, waste: WasteTools, news: NewsTools, strava: StravaTools,
    solar: ZonneplanTools,
) : McpToolProvider {
    private data class Binding(val bean: Any, val prefix: String, val read: Set<String>)
    private val bindings = listOf(
        Binding(nutrition, "nutrition", setOf("getDayNutrition", "getWeekNutrition", "getInsights")),
        Binding(diary, "diary", setOf("getDayTimeline")), Binding(calendar, "calendar", setOf("upcomingEvents", "findEvents")),
        Binding(docs, "documents", setOf("readDoc")), Binding(watches, "watches", setOf("listWatches")),
        Binding(mower, "mower", setOf("getMowerStatus")), Binding(push, "notifications", emptySet()),
        Binding(wind, "weather", setOf("getWindWaterinfoIJmuiden", "getWindWindfinderIJmuiden", "getWindForecastWindfinderIJmuiden", "getWindForecastOpenMeteoIJmuiden")),
        Binding(weather, "weather", setOf("getRainForecastNextHours", "getWeatherForecast")),
        Binding(tide, "weather", setOf("getWaterLevelForecast", "getTideExtremes")),
        Binding(air, "weather", setOf("getAirQualityAndUvForecast", "getPollenForecast")),
        Binding(waste, "weather", setOf("getWastePickups")), Binding(news, "news", setOf("getLatestNews")),
        Binding(strava, "activity", setOf("getRecentActivities")), Binding(solar, "home", setOf("getSolarStatus")),
    )
    override fun tools(): List<McpAction> = bindings.flatMap { b -> ToolCallbacks.from(b.bean).map { callback ->
        val d = callback.toolDefinition
        val name = d.name().replace(Regex("([a-z0-9])([A-Z])"), "$1_$2").lowercase()
        val schema = mapper.readTree(d.inputSchema()) as ObjectNode
        schema.put("additionalProperties", false)
        McpAction("${b.prefix}_$name", "${b.prefix}:${if (d.name() in b.read) "read" else "write"}",
            d.description() + " Rechtstreeks via MCP; geen assistent-chat of extra routeringsmodel." +
                (if (d.name() in setOf("logMeal", "correctMeal")) " Deze actie start wel de bestaande asynchrone AI-analyse voor voedingswaarden." else ""), schema,
            write = d.name() !in b.read, openWorld = b.prefix in setOf("notifications", "mower"),
            available = { when (b.prefix) {
                "calendar", "documents" -> !secrets.googleOAuthRefreshToken.isNullOrBlank() && !secrets.googleOAuthClientSecret.isNullOrBlank()
                "mower" -> !secrets.husqvarnaAppKey.isNullOrBlank() && !secrets.husqvarnaAppSecret.isNullOrBlank()
                "notifications" -> secrets.firebaseConfigured
                "activity" -> !secrets.stravaRefreshToken.isNullOrBlank()
                "home" -> !secrets.homeAssistantUrl.isNullOrBlank() && !secrets.homeAssistantToken.isNullOrBlank()
                else -> true
            } },
            execute = { args, _ -> McpOutput.text(callback.call(mapper.writeValueAsString(args.deepCopy<ObjectNode>().also { it.remove("requestId") }))) })
    } }
}
