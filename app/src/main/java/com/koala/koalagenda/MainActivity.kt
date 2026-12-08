package com.koala.koalagenda

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import java.time.LocalDate
import java.time.YearMonth

sealed interface Screen {
    data object Month : Screen
    data class Day(val date: LocalDate) : Screen
    data class Event(val e: Evenement, val isNew: Boolean, val from: Screen, val autres: List<LocalDate> = emptyList()) : Screen
    data class Periode(val debut: LocalDate, val from: Screen) : Screen
    data object Roulements : Screen
    data object Compteurs : Screen
    data object Reglages : Screen
    data object Apparence : Screen
    data object Recherche : Screen
    data object Anniversaires : Screen
    data class AnnivEdit(val a: Anniversaire, val isNew: Boolean, val from: Screen) : Screen
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        Theme.charger(this)
        val crash = java.io.File(filesDir, "crash.txt")
        val ancien = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                crash.writeText("Koalagenda ${BuildConfig.VERSION_NAME} · Android ${Build.VERSION.RELEASE} · ${Build.MODEL}\n\n" + e.stackTraceToString())
            }
            ancien?.uncaughtException(t, e)
        }
        if (crash.exists()) {
            val texte = runCatching { crash.readText() }.getOrDefault("")
            setContent {
                KoalagendaTheme {
                    Surface(Modifier.fillMaxSize(), color = Navy) {
                        CrashScreen(texte) { crash.delete(); recreate() }
                    }
                }
            }
            return
        }
        Rappels.canal(this)
        Theme.charger(this)
        val repo = Repo.get(this)
        repo.listen()
        setContent {
            KoalagendaTheme {
                val clair = Clair
                LaunchedEffect(clair) {
                    val style = if (clair) SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                    else SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    this@MainActivity.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                }
                Surface(Modifier.fillMaxSize(), color = Navy) { App(repo) }
            }
        }
    }
}

@Composable
fun App(repo: Repo) {
    val ctx = LocalContext.current
    var signedIn by remember { mutableStateOf(repo.signedIn) }
    var moi by remember { mutableStateOf(repo.moi) }
    if (!signedIn) {
        LoginScreen(repo) { signedIn = true }
        return
    }
    val m = moi
    if (m == null) {
        WhoScreen { w -> repo.moi = w; moi = w; repo.replanifierRappels() }
        return
    }

    val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33) notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    var screen by remember { mutableStateOf<Screen>(Screen.Month) }
    var mois by remember { mutableStateOf(YearMonth.now()) }
    var selection by remember { mutableStateOf<Selection?>(null) }
    var vueSemaine by remember { mutableStateOf(false) }
    var semaine by remember { mutableStateOf(lundi(LocalDate.now())) }
    val state by repo.state.collectAsState()
    // Annulation de la dernière modification groupée (échange, congés, Ordo, période)
    var annul by remember { mutableStateOf<Pair<String, List<Jour>>?>(null) }
    LaunchedEffect(annul) { if (annul != null) { kotlinx.coroutines.delay(7000); annul = null } }
    fun appliquer(l: List<Jour>, message: String) {
        if (l.isEmpty()) { toast(ctx, "Aucun changement"); return }
        val avant = l.map { state.jours[it.id] ?: Jour(it.who, it.date) }
        repo.saveJours(l)
        annul = message to avant
    }
    val upd = remember { UpdateState() }
    LaunchedEffect(Unit) { upd.info = runCatching { Updater.check() }.getOrNull() }

    fun nouveau(date: LocalDate) = Evenement(date = date, auteur = m.id, pour = "deux", rappel = 60, heure = "")

    androidx.compose.runtime.CompositionLocalProvider(LocalCouleurs provides state.couleurs) {
    Box(Modifier.fillMaxSize()) {
        when (val s = screen) {
            Screen.Month -> MonthScreen(
                state, m, upd, mois, { mois = it },
                onDay = { screen = Screen.Day(it) },
                onEvent = { screen = Screen.Event(it, false, Screen.Month) },
                onNewEvent = {
                    val today = LocalDate.now()
                    val d = if (YearMonth.from(today) == mois) today else mois.atDay(1)
                    screen = Screen.Event(nouveau(d), true, Screen.Month)
                },
                onReglages = { screen = Screen.Reglages },
                onNewAnniv = { screen = Screen.AnnivEdit(Anniversaire(), true, Screen.Month) },
                onNewEvt = {
                    val today = LocalDate.now()
                    val d = if (YearMonth.from(today) == mois) today else mois.atDay(1)
                    screen = Screen.Event(nouveau(d).copy(type = "evt", rappel = -1), true, Screen.Month)
                },
                vueSemaine = vueSemaine,
                onVue = { v ->
                    vueSemaine = v
                    // garder la même période en basculant
                    if (v) semaine = lundi(if (YearMonth.from(LocalDate.now()) == mois) LocalDate.now() else mois.atDay(1))
                    else mois = YearMonth.from(semaine.plusDays(3))
                },
                semaine = semaine,
                onSemaine = { semaine = it; mois = YearMonth.from(it.plusDays(3)) },
                onRecherche = { screen = Screen.Recherche },
                onActionSel = { action, qui, jours ->
                    val tries = jours.sorted()
                    when (action) {
                        "rdv" -> screen = Screen.Event(nouveau(tries.first()), true, Screen.Month, tries.drop(1))
                        "evt" -> {
                            val suite = tries.zipWithNext().all { (a, b) -> b == a.plusDays(1) }
                            screen = if (suite) Screen.Event(nouveau(tries.first()).copy(type = "evt", rappel = -1, fin = tries.last().takeIf { tries.size > 1 }), true, Screen.Month)
                            else Screen.Event(nouveau(tries.first()).copy(type = "evt", rappel = -1), true, Screen.Month, tries.drop(1))
                        }
                        else -> {
                            val now = System.currentTimeMillis()
                            val l = qui.flatMap { w ->
                                when (action) {
                                    "ordo" -> appliquerOrdo(state.roulement(w), state.jours, w, emptySet(), jours, now)
                                    "sup" -> tries.map { d -> (state.jour(w, d) ?: Jour(w, d)).let { it.copy(heureSup = true, etat = if (state.vu(w, d).etat.off) Etat.TRAVAIL else it.etat, majLe = now) } }
                                    else -> {
                                        val e = when (action) {
                                            "conge" -> Etat.CONGE; "recup" -> Etat.RECUP; "frac" -> Etat.FRAC
                                            "repos" -> Etat.REPOS; else -> Etat.TRAVAIL
                                        }
                                        tries.map { d -> (state.jour(w, d) ?: Jour(w, d)).copy(etat = e, majLe = now) }
                                    }
                                }
                            }
                            appliquer(l, "${tries.size} jour(s) · ${qui.joinToString(" et ") { it.label }}")
                        }
                    }
                },
                selection = selection,
                onSelection = { selection = it },
                onValider = { sel ->
                    val now = System.currentTimeMillis()
                    if (sel.echange) {
                        val (a, b) = sel.jours.sorted().let { it[0] to it[1] }
                        val res = sel.qui.associateWith { w -> echangerRepos(state.roulement(w), state.jours, w, a, b, now) }
                        val ok = res.filterValues { it != null }
                        val ko = res.filterValues { it == null }.keys
                        if (ok.isNotEmpty()) appliquer(ok.values.flatMap { it!! }, "Repos déplacé")
                        if (ko.isNotEmpty()) toast(ctx, "Impossible pour ${ko.joinToString(" et ") { it.label }} : choisis un jour travaillé")
                        else selection = null
                    } else {
                        val l = if (sel.ordo) appliquerOrdo(state.roulement(sel.who), state.jours, sel.who, sel.avant, sel.jours, now)
                        else appliquerEtat(state.jours, sel.who, sel.etat, sel.avant, sel.jours, now)
                        appliquer(l, "${l.size} jour(s) modifié(s)")
                        selection = null
                    }
                },
            )

            Screen.Reglages -> ReglagesScreen(
                m, upd,
                onRoulements = { screen = Screen.Roulements },
                onCompteurs = { screen = Screen.Compteurs },
                onChangeMoi = { repo.moi = null; moi = null; screen = Screen.Month },
                onSignOut = { repo.signOut(); signedIn = false; screen = Screen.Month },
                onApparence = { screen = Screen.Apparence },
                onAnniversaires = { screen = Screen.Anniversaires },
                onRappels = { repo.replanifierRappels() },
                onExporter = { repo.exporter() },
                onImporter = { repo.importer(it) },
                enfants = state.enfants,
                onEnfants = { repo.saveEnfants(it) },

                onBack = { screen = Screen.Month },
            )

            Screen.Recherche -> RechercheScreen(
                state, m,
                onEvent = { screen = Screen.Event(it, false, Screen.Recherche) },
                onAnniv = { screen = Screen.AnnivEdit(it, false, Screen.Recherche) },
                onBack = { screen = Screen.Month },
            )

            Screen.Apparence -> ApparenceScreen(
                onCouleur = { w, c -> repo.saveCouleur(w, c) },
                onBack = { screen = Screen.Reglages },
            )

            Screen.Anniversaires -> AnniversairesScreen(
                state,
                onEdit = { screen = Screen.AnnivEdit(it, false, Screen.Anniversaires) },
                onNew = { screen = Screen.AnnivEdit(Anniversaire(), true, Screen.Anniversaires) },
                onCouple = { repo.saveCouple(it, true) },
                onBack = { screen = Screen.Reglages },
            )

            is Screen.AnnivEdit -> AnniversaireEditScreen(
                s.a, s.isNew,
                onSave = { repo.saveAnniversaire(it); screen = s.from },
                onDelete = { repo.deleteAnniversaire(it); screen = s.from },
                onBack = { screen = s.from },
            )

            is Screen.Day -> DayScreen(
                repo, state, m, s.date,
                onBack = { screen = Screen.Month },
                onEvent = { screen = Screen.Event(it, false, s) },
                onNewEvent = { screen = Screen.Event(nouveau(s.date), true, s) },
                onAnniv = { screen = Screen.AnnivEdit(it, false, s) },
                onPeriode = { screen = Screen.Periode(s.date, s) },
            )

            is Screen.Event -> EventScreen(
                s.e, s.isNew, m,
                onSave = {
                    repo.saveEvenement(it)
                    // Sélection de plusieurs jours : une copie par jour
                    s.autres.forEach { d -> repo.saveEvenement(it.copy(id = java.util.UUID.randomUUID().toString(), date = d, fin = null)) }
                    if (it.rappel >= 0 && (it.rappelA() ?: 0L) <= System.currentTimeMillis() && it.date >= LocalDate.now())
                        toast(ctx, "Rdv enregistré (l'heure du rappel est déjà passée)")
                    mois = YearMonth.from(it.date)
                    screen = when (s.from) { is Screen.Day -> Screen.Day(it.date); Screen.Recherche -> Screen.Recherche; else -> Screen.Month }
                },
                onDelete = { repo.deleteEvenement(it); screen = s.from },
                onBack = { screen = s.from },
            )

            is Screen.Periode -> PeriodeScreen(
                state, m, s.debut,
                onApply = {
                    appliquer(it, "${it.size} jour(s) modifié(s)")
                    screen = s.from
                },
                onBack = { screen = s.from },
            )

            Screen.Roulements -> RoulementScreen(
                state, m,
                onSave = { w, r -> repo.saveRoulement(w, r); toast(ctx, "Roulement de ${w.label} enregistré"); screen = Screen.Reglages },
                onBack = { screen = Screen.Reglages },
            )

            Screen.Compteurs -> CompteursScreen(state, onBack = { screen = Screen.Reglages })
        }
        annul?.let { (msg, avant) ->
            Row(
                Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(16.dp).fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp)).background(Navy4).padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(msg, color = Encre, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = { repo.saveJours(avant); annul = null; toast(ctx, "Annulé") }) {
                    Text("Annuler", color = Yellow, fontWeight = FontWeight.Black)
                }
            }
        }
    }
}
}
