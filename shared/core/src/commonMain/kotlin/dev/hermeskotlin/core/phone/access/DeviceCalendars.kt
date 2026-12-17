package dev.hermeskotlin.core.phone.access

/** The phone's calendars, for choosing which ones an agent sees and may add to. */
interface DeviceCalendars {
    /**
     * Every calendar the phone shows, each [ConnectorCalendar.writable] when events can be added to it; empty without
     * calendar access. [ConnectorCalendar.title] names the account too when two calendars share a name.
     */
    suspend fun list(): List<ConnectorCalendar>
}
