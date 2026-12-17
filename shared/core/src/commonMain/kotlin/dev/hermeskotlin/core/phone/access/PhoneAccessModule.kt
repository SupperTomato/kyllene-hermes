package dev.hermeskotlin.core.phone.access

import dev.hermeskotlin.core.sessions.SessionsApi
import org.koin.dsl.bind
import org.koin.dsl.module

/** Phone access (round 3): the connector's queue, per-agent access, the activity log, timed approvals, the people list. */
val phoneAccessCoreModule = module {
    single { ConnectorApi(get()) }
    single { PhoneAccessStore(get(), get()) }
    single { PhoneActivityLog(get(), get()) }
    single { PhoneApprovalGrants(get(), get()) }
    single { PeopleBook(get(), get()) }
    single { GatewayPhoneFiles(get(), get<SessionsApi>().uploads) }
    single { PhoneAccessGate(get()) } bind PhoneToolGate::class
}
