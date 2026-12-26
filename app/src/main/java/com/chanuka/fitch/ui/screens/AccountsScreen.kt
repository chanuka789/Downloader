package com.chanuka.fitch.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chanuka.fitch.Repo
import com.chanuka.fitch.auth.SignInActivity
import com.chanuka.fitch.engine.Site
import com.chanuka.fitch.ui.components.Fitch
import com.chanuka.fitch.ui.components.FitchCard
import com.chanuka.fitch.ui.components.PrimaryButton
import com.chanuka.fitch.ui.components.ScreenTitle
import com.chanuka.fitch.ui.components.SecondaryButton
import com.chanuka.fitch.ui.components.SectionHeader
import com.chanuka.fitch.ui.theme.LocalTallyColors
import com.chanuka.fitch.ui.theme.Lucide
import java.text.DateFormat
import java.util.Date

@Composable
fun AccountsScreen() {
    val c = LocalTallyColors.current
    val context = LocalContext.current
    val repo = remember { Repo.get(context) }
    val status by repo.sessions.status.collectAsState()
    val settings by repo.prefs.settings.collectAsState()

    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = Fitch.ScreenPadding, end = Fitch.ScreenPadding, top = 20.dp, bottom = Fitch.BottomSpace),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item { ScreenTitle("Accounts", "For private posts and stories", Modifier.widthIn(max = 640.dp)) }
        listOf(Site.INSTAGRAM to listOf(Color(0xFFF2B27F), Color(0xFFC05F3B)), Site.FACEBOOK to listOf(Color(0xFF8FA8D8), Color(0xFF4F6E91))).forEach { (site, colors) ->
            item {
                val on = status[site] == true
                val expired = on && site.name in settings.expired
                val session = remember(on) { if (on) repo.sessions.get(site) else null }
                FitchCard(Modifier.widthIn(max = 640.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                        Box(Modifier.size(46.dp).background(Brush.linearGradient(colors), Fitch.IconShape), contentAlignment = Alignment.Center) {
                            Text(site.label.take(1), style = MaterialTheme.typography.titleLarge, color = Color.White)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(site.label, style = MaterialTheme.typography.titleMedium, color = c.ink)
                            Text(
                                if (expired) "${site.label} ended this sign-in" else if (on) "Signed in" + (session?.name?.let { " as $it" } ?: "") else "Not signed in",
                                style = MaterialTheme.typography.bodyMedium, color = if (expired) c.dangerInk else if (on) c.goodInk else c.soft,
                            )
                            if (on && session != null) Text(
                                "Since " + DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(session.savedAt)),
                                style = MaterialTheme.typography.bodySmall, color = c.soft,
                            )
                        }
                    }
                    Row(Modifier.padding(top = 14.dp)) {
                        if (expired) PrimaryButton("Sign in again", { context.startActivity(SignInActivity.intent(context, site)) }, Modifier.fillMaxWidth())
                        else if (on) SecondaryButton("Sign out", { repo.sessions.signOut(site) }, Modifier.fillMaxWidth(), danger = true)
                        else PrimaryButton("Sign in to ${site.label}", { context.startActivity(SignInActivity.intent(context, site)) }, Modifier.fillMaxWidth())
                    }
                }
            }
        }
        item { SectionHeader("How your account stays safe", Modifier.widthIn(max = 640.dp)) }
        item {
            FitchCard(Modifier.widthIn(max = 640.dp)) {
                listOf(
                    Lucide.KeyRound to "You type your password on Instagram's or Facebook's own page. Fitch never sees or saves it.",
                    Lucide.Lock to "Fitch keeps only the sign-in session, encrypted with a key locked inside this phone.",
                    Lucide.EyeOff to "Sessions are never backed up or sent anywhere. Sign out deletes them.",
                    Lucide.ShieldCheck to "Fitch reads one item at a time with short pauses, like a person. Very heavy use can still make Instagram or Facebook ask for a security check, so a second account is the safest choice.",
                ).forEach { (icon, text) ->
                    Row(Modifier.padding(vertical = 7.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(icon, null, tint = c.accent, modifier = Modifier.size(18.dp).padding(top = 2.dp))
                        Text(text, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp), color = c.soft)
                    }
                }
            }
        }
    }
}
