package com.music.aurelis.data.listentogether
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test
class ConnectionDiagnosticTest {
    private fun parse(s:String)=Json.parseToJsonElement(s).jsonObject
    @Test fun validatesProviderAndBoolean() {
        assertEquals(DiagnosticStatus.Reachable, ConnectionDiagnostic.fromResponse("render",200,parse("""{"ok":true,"provider":"render"}"""),5).status)
        assertEquals(DiagnosticStatus.InvalidResponse, ConnectionDiagnostic.fromResponse("render",200,parse("""{"ok":"true","provider":"render"}"""),5).status)
        assertEquals(DiagnosticStatus.InvalidResponse, ConnectionDiagnostic.fromResponse("render",200,parse("""{"ok":true,"provider":"cloudflare"}"""),5).status)
    }
    @Test fun rejectsHttpErrorAndMissingPayload() {
        assertEquals(DiagnosticStatus.HttpError, ConnectionDiagnostic.fromResponse("render",503,null,10).status)
        assertEquals(DiagnosticStatus.InvalidResponse, ConnectionDiagnostic.fromResponse("render",200,null,10).status)
    }
}
