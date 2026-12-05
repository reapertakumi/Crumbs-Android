package io.github.reapertakumi.crumbs

import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException

/** Finding Crumbs on the network and signing in. */
object Connect {
    sealed interface Result {
        /** Crumbs answered at base; state is /api/state. */
        data class Found(val base: String, val state: JSONObject) : Result
        data class Untrusted(val host: String, val fingerprint: String) : Result
        data class Failed(val why: String) : Result
    }

    /** Saves the addresses and finds the one that answers now. Runs on a background thread. */
    fun find(c: Context, home: String, away: String): Result {
        Prefs.p(c).edit().putString("home", Prefs.cleanAddress(home)).putString("remote", Prefs.cleanAddress(away)).apply()
        Net.forget()
        val base = Net.server(c, true)
        if (base != null) {
            return try {
                val st = Net.get(c, base, "/api/state")
                Result.Found(base, if (st.locked()) JSONObject().put("locked", true) else st.json())
            } catch (e: IOException) {
                Result.Failed("Crumbs stopped answering. Try again.")
            }
        }
        // nothing answered: say why, when we can tell
        for (a in listOf(Prefs.home(c), Prefs.remote(c)).filter { it.isNotEmpty() }) {
            try {
                Net.call(c, a, "GET", "/api/state", null, null, 5000)
            } catch (e: Exception) {
                Tls.untrusted(e)?.let { return Result.Untrusted(it.host, it.fingerprint) }
            }
        }
        return Result.Failed(
            if (Prefs.remote(c).isEmpty()) "Can't reach Crumbs at ${Prefs.home(c)}. Is the address right, and is your phone on the same Wi-Fi as the Pi?"
            else "Can't reach Crumbs at either address. Is the Pi on, and is Tailscale connected?"
        )
    }

    /** Signs in with a one-year token, like the browser extension. Returns an error, or null when signed in. */
    fun signIn(c: Context, base: String, user: String, password: String): String? = try {
        val r = Net.postJson(c, base, "/api/token", JSONObject().put("username", user.trim()).put("password", password).put("name", "Android app"))
        when {
            r.ok() -> {
                val o = r.json()
                Prefs.setSession(c, o.optString("token"))
                o.optJSONObject("user")?.let { Prefs.setUser(c, it, false) }
                null
            }
            r.code == 404 || r.code == 405 -> "This Crumbs is too old for the app. Update Crumbs on the Pi."
            r.locked() -> "Crumbs is locked."
            else -> r.error()
        }
    } catch (e: IOException) {
        "Crumbs didn't answer. Try again."
    }

    /** Unlocks an encrypted Crumbs after a restart. */
    fun unlock(c: Context, base: String, key: String): String? = try {
        val r = Net.postJson(c, base, "/api/unlock", JSONObject().put("key", key))
        if (r.ok() || r.code == 409) null else r.error()
    } catch (e: IOException) {
        "Crumbs didn't answer. Try again."
    }

    fun signOut(c: Context) {
        val token = Prefs.session(c)
        val base = Net.lastGood(c)
        if (token.isNotEmpty() && base.isNotEmpty()) Thread {
            try { Net.call(c, base, "POST", "/api/logout", ByteArray(0), "application/json", 5000) } catch (_: Exception) {}
            Prefs.setSession(c, "")
        }.start() else Prefs.setSession(c, "")
        Prefs.p(c).edit().putBoolean("guest", false).putString("user", "").putLong("lastSync", 0).apply()
        Store.clear()
    }
}

@Composable
fun LoginScreen(onDone: () -> Unit) {
    val c = LocalContext.current
    val scope = rememberCoroutineScope()
    var home by remember { mutableStateOf(Prefs.home(c)) }
    var away by remember { mutableStateOf(Prefs.remote(c)) }
    var base by remember { mutableStateOf<String?>(null) }
    var needKey by remember { mutableStateOf(false) }
    var key by remember { mutableStateOf("") }
    var user by remember { mutableStateOf(Prefs.username(c)) }
    var pass by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    var trust by remember { mutableStateOf<Connect.Result.Untrusted?>(null) }

    fun connect() {
        busy = true; msg = ""
        scope.launch {
            val r = withContext(Dispatchers.IO) { Connect.find(c, home, away) }
            busy = false
            when (r) {
                is Connect.Result.Untrusted -> trust = r
                is Connect.Result.Failed -> msg = r.why
                is Connect.Result.Found -> {
                    base = r.base
                    val st = r.state
                    when {
                        st.optBoolean("locked") -> { needKey = true; msg = "Crumbs is locked. Type the database key to unlock it." }
                        st.optBoolean("setup") -> msg = "Crumbs isn't set up yet. Open ${r.base} in a browser and create your account first."
                        st.optJSONObject("user") != null && Prefs.session(c).isNotEmpty() -> onDone()
                        st.optJSONObject("user") != null && st.optBoolean("guest") -> {
                            Prefs.setUser(c, st.getJSONObject("user"), true); onDone()
                        }
                        else -> { needKey = false; msg = "" }
                    }
                }
            }
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Spacer(Modifier.size(24.dp))
            Image(painterResource(R.drawable.logo), null, Modifier.size(56.dp),
                colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onBackground))
            Text("Crumbs", fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Text("Your bookmarks from your Pi, on your phone. Everything is kept on the phone too, so it works offline.",
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.size(8.dp))

            if (base == null) {
                OutlinedTextField(home, { home = it }, label = { Text("Home address") }, placeholder = { Text("192.168.1.20:9099") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth(),
                    supportingText = { Text("The address you use in the browser at home") })
                OutlinedTextField(away, { away = it }, label = { Text("Away address (optional)") }, placeholder = { Text("crumbs.tail1234.ts.net:9099") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth(),
                    supportingText = { Text("Your Pi over Tailscale. The app uses whichever answers, home first.") })
                Button(onClick = ::connect, enabled = !busy && (home.isNotBlank() || away.isNotBlank()),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)) { Text("Connect") }
            } else if (needKey) {
                Text("Connected to $base", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                OutlinedTextField(key, { key = it }, label = { Text("Database key") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                Button(onClick = {
                    busy = true
                    scope.launch {
                        val err = withContext(Dispatchers.IO) { Connect.unlock(c, base!!, key) }
                        busy = false
                        if (err != null) msg = err else { key = ""; connect() }
                    }
                }, enabled = !busy && key.isNotEmpty(), modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)) { Text("Unlock") }
            } else {
                Text("Connected to $base", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                OutlinedTextField(user, { user = it }, label = { Text("Username") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(pass, { pass = it }, label = { Text("Password") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
                Button(onClick = {
                    busy = true; msg = ""
                    scope.launch {
                        val err = withContext(Dispatchers.IO) { Connect.signIn(c, base!!, user, pass) }
                        busy = false
                        if (err == null) onDone() else msg = err
                    }
                }, enabled = !busy && user.isNotBlank() && pass.isNotEmpty(), modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)) {
                    Text("Sign in")
                }
                TextButton(onClick = { base = null; msg = "" }) { Text("Change address") }
            }
            if (busy) CircularProgressIndicator(Modifier.size(28.dp).align(Alignment.CenterHorizontally))
            if (msg.isNotEmpty()) Text(msg, color = MaterialTheme.colorScheme.error)
        }
    }

    trust?.let { t ->
        TrustDialog(t, onDismiss = { trust = null }) { Tls.pin(c, t.host, t.fingerprint); trust = null; connect() }
    }
}

@Composable
fun TrustDialog(t: Connect.Result.Untrusted, onDismiss: () -> Unit, onTrust: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Trust this certificate?") },
        text = {
            Text("${t.host} uses its own certificate (Crumbs makes one on the Pi). Trust it only if this is your Pi.\n\n" +
                "Fingerprint: ${Tls.shortFp(t.fingerprint)}")
        },
        confirmButton = { TextButton(onClick = onTrust) { Text("Trust") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
