package app.dimmer.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime

@Serializable
enum class Weekday {
    @SerialName("mon") MONDAY,
    @SerialName("tue") TUESDAY,
    @SerialName("wed") WEDNESDAY,
    @SerialName("thu") THURSDAY,
    @SerialName("fri") FRIDAY,
    @SerialName("sat") SATURDAY,
    @SerialName("sun") SUNDAY;

    companion object {
        fun of(day: DayOfWeek): Weekday = entries[day.ordinal]
    }
}

/**
 * Blocks [sections] and turns apps grey at set times. It is added to the normal settings and never allows anything.
 *
 * [start] and [end] are minutes after midnight. When [end] isn't after [start] it lasts into the next day, and
 * belongs to the day it began. [days] are those beginnings.
 */
@Serializable
data class Schedule(
    val id: Int,
    val days: Set<Weekday> = emptySet(),
    val start: Int = 9 * 60,
    val end: Int = 17 * 60,
    /** Null means every app that Dimmer controls, also ones added later. */
    val apps: Set<SocialApp>? = null,
    val sections: Set<Section> = emptySet(),
    val greyscale: Boolean = false,
    val enabled: Boolean = true,
) {
    fun covers(app: SocialApp): Boolean = apps == null || app in apps

    /** When it runs after beginning on [date], or null if it doesn't begin then. */
    internal fun runOn(date: LocalDate, now: ZonedDateTime): Run? {
        if (!enabled || Weekday.of(date.dayOfWeek) !in days) return null
        // The zone decides what a time that is skipped or comes twice on this date means.
        fun at(day: LocalDate, minute: Int) = day.atTime(LocalTime.of(minute / 60, minute % 60)).atZone(now.zone)
        val run = Run(at(date, start), at(if (end > start) date else date.plusDays(1), end))
        // A start in a skipped hour moves on, and can then come after the end.
        return run.takeIf { it.from.isBefore(it.to) }
    }

    internal data class Run(val from: ZonedDateTime, val to: ZonedDateTime) {
        operator fun contains(now: ZonedDateTime) = !now.isBefore(from) && now.isBefore(to)
    }

    companion object {
        const val MINUTES_A_DAY = 24 * 60
    }
}

/** An app's settings at one moment, with the schedules that run then. */
data class Effective(
    val settings: AppSettings,
    /** What only a schedule blocks now. */
    val blocked: Map<Section, Ending> = emptyMap(),
    /** Set while a schedule is what turns the app grey. */
    val grey: Ending? = null,
)

/** When a schedule stops having an effect. [at] is null when that takes more than a day, or never happens. */
data class Ending(val at: ZonedDateTime?)

object Schedules {
    /** [settings] are the app's normal ones. */
    fun effective(schedules: List<Schedule>, app: SocialApp, settings: AppSettings, now: ZonedDateTime): Effective {
        val runs = schedules.filter { it.covers(app) }.flatMap { schedule -> runsAround(schedule, now).map { schedule to it } }
        /** One schedule can take over from another, so this goes on for as long as any of them has the effect. */
        fun ending(has: (Schedule) -> Boolean): Ending? {
            val theirs = runs.filter { has(it.first) }.map { it.second }
            var end = now
            while (true) end = theirs.filter { end in it }.maxOfOrNull { it.to } ?: break
            return if (end == now) null else Ending(end.takeIf { it <= now.plusDays(1) })
        }
        val blocked = app.sections.filterNot(settings::blocks)
            .mapNotNull { section -> ending { section in it.sections }?.let { section to it } }.toMap()
        val grey = if (settings.greyscale == GreyscaleMode.WHOLE_APP) null else ending { it.greyscale }
        return Effective(
            settings.copy(
                sections = settings.sections + blocked.keys.associateWith { SectionMode.BLOCK },
                greyscale = if (grey != null) GreyscaleMode.WHOLE_APP else settings.greyscale,
            ),
            blocked,
            grey,
        )
    }

    /** The next time a schedule begins or ends within a day, or null. Until then [effective] gives the same settings. */
    fun nextChange(schedules: List<Schedule>, now: ZonedDateTime): ZonedDateTime? =
        schedules.flatMap { runsAround(it, now) }.flatMap { listOf(it.from, it.to) }.filter { it.isAfter(now) }.minOrNull()

    fun isRunning(schedule: Schedule, now: ZonedDateTime): Boolean = runsAround(schedule, now).any { now in it }

    /** One that began yesterday can still run. */
    private fun runsAround(schedule: Schedule, now: ZonedDateTime): List<Schedule.Run> {
        val today = now.toLocalDate()
        return listOf(today.minusDays(1), today, today.plusDays(1)).mapNotNull { schedule.runOn(it, now) }
    }
}
