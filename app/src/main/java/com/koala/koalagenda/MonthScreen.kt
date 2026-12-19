@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.koala.koalagenda

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

val FondEnfants: Color get() = Theme.enfants
val CouleurFerie: Color get() = Theme.ferie
val CouleurEvt = Color(0xFFF08A6A)
val CouleurCouple = Color(0xFFFF5C8A)
val CouleurVacances = Color(0xFF8CE99A)

/** Texte sans marge interne : centré pour de vrai dans les petites cases. */
val Serre = androidx.compose.ui.text.TextStyle(
    platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false),
    lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(
        androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center,
        androidx.compose.ui.text.style.LineHeightStyle.Trim.Both,
    ),
)

/** Saisie sur plusieurs jours (Ordo ou congés), sur un ou plusieurs mois. */
data class Selection(
    val ordo: Boolean, val etat: Etat, val avant: Set<LocalDate>, val jours: Set<LocalDate>,
    val echange: Boolean = false, val who: Who = Who.THOMAS,
    /** Échange : personne(s) dont on déplace le repos, choisie(s) au premier jour touché. */
    val qui: Set<Who> = emptySet(),
    /** Sélection libre (appui long) : on choisit ensuite quoi ajouter. */
    val libre: Boolean = false,
)

@Composable
fun MonthScreen(
    state: AgendaState,
    moi: Who,
    upd: UpdateState,
    mois: YearMonth,
    onMois: (YearMonth) -> Unit,
    onDay: (LocalDate) -> Unit,
    onEvent: (Evenement) -> Unit,
    onNewEvent: () -> Unit,
    onReglages: () -> Unit,
    onNewAnniv: () -> Unit,
    onNewEvt: () -> Unit,
    vueSemaine: Boolean,
    onVue: (Boolean) -> Unit,
    semaine: LocalDate,
    onSemaine: (LocalDate) -> Unit,
    onRecherche: () -> Unit,
    onActionSel: (String, Set<Who>, Set<LocalDate>) -> Unit,
    selection: Selection?,
    onSelection: (Selection?) -> Unit,
    onValider: (Selection) -> Unit,
) {
    var menuPlus by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    androidx.activity.compose.BackHandler(enabled = selection != null) { onSelection(null) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var choixQui by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<LocalDate?>(null) }
    val premierJour: (Selection, LocalDate) -> Unit = { sel, d ->
        val off = Who.entries.filter { state.vu(it, d).etat.off }
        when (off.size) {
            0 -> toast(ctx, "Touche d'abord un jour de repos")
            1 -> onSelection(sel.copy(jours = setOf(d), qui = setOf(off[0])))
            else -> choixQui = d
        }
    }
    val clicJour: (LocalDate) -> Unit = { d ->
        val sel = selection
        when {
            sel == null -> onDay(d)
            sel.echange -> when {
                d in sel.jours -> onSelection(sel.copy(jours = emptySet(), qui = emptySet()))
                sel.jours.size == 1 -> onSelection(sel.copy(jours = sel.jours + d))
                else -> premierJour(sel, d)
            }
            else -> {
                val j = if (d in sel.jours) sel.jours - d else sel.jours + d
                if (sel.libre && j.isEmpty()) onSelection(null) else onSelection(sel.copy(jours = j))
            }
        }
    }
    val clicLong: (LocalDate) -> Unit = { d ->
        if (selection == null) onSelection(Selection(false, Etat.REPOS, emptySet(), setOf(d), who = moi, libre = true))
        else clicJour(d)
    }
    var menuSel by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    if (menuSel && selection != null) MenuSelection(
        moi, selection.jours.size,
        onDismiss = { menuSel = false },
        onAction = { action, qui -> menuSel = false; onActionSel(action, qui, selection.jours); onSelection(null) },
    )
    choixQui?.let { d ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { choixQui = null },
            title = { Text("Quel repos déplacer ?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf(setOf(Who.THOMAS) to "Thomas", setOf(Who.CINDY) to "Cindy", Who.entries.toSet() to "Les deux").forEach { (q, nom) ->
                        androidx.compose.material3.Button(
                            onClick = {
                                choixQui = null
                                selection?.let { onSelection(it.copy(jours = setOf(d), qui = q)) }
                            },
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                                containerColor = if (q.size == 1) whoColor(q.first()) else Yellow, contentColor = Sombre,
                            ),
                        ) { Text(nom, fontWeight = FontWeight.Bold, fontSize = 16.sp) }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { androidx.compose.material3.TextButton(onClick = { choixQui = null }) { Text("Annuler") } },
        )
    }
    val today = LocalDate.now()
    val parJour = androidx.compose.runtime.remember(state.evenements, moi) {
        val m = mutableMapOf<LocalDate, MutableList<Evenement>>()
        state.evenements.filter { it.visiblePar(moi) }.forEach { e ->
            var x = e.date
            var n = 0
            while (!x.isAfter(e.dernierJour) && n < 400) { m.getOrPut(x) { mutableListOf() } += e; x = x.plusDays(1); n++ }
        }
        m
    }
    val estMoisCourant = mois == YearMonth.from(today)

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            // En-tête
            Row(
                Modifier.fillMaxWidth().height(48.dp).padding(start = 16.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Partie gauche compressible : les boutons de droite restent toujours visibles
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.foundation.Image(
                        androidx.compose.ui.res.painterResource(R.drawable.logo), null,
                        Modifier.size(32.dp).clip(RoundedCornerShape(9.dp)),
                    )
                    Text(
                        BuildConfig.VERSION_NAME, color = Muted.copy(alpha = 0.6f), fontSize = 10.sp, maxLines = 1,
                        modifier = Modifier.padding(start = 6.dp, top = 8.dp),
                    )
                }
                Box(Modifier.padding(end = 10.dp).size(7.dp).clip(CircleShape).background(if (state.pending) Yellow else Color.Transparent))
                Box(
                    Modifier.size(38.dp).clip(CircleShape).clickable { onRecherche() },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.Search, "Rechercher", tint = Muted) }
                Box(
                    Modifier.padding(start = 2.dp).clip(RoundedCornerShape(50)).background(Navy3)
                        .clickable { onVue(!vueSemaine) }.padding(horizontal = 10.dp, vertical = 6.dp),
                ) { Text(if (vueSemaine) "Sem." else "Mois", color = Encre, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
                Box {
                    Box(
                        Modifier.padding(start = 8.dp).size(36.dp).clip(CircleShape).background(Yellow).clickable { menuPlus = true },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Filled.Add, "Ajouter", tint = Sombre) }
                }
                if (menuPlus) MenuAjout(
                    couleurMoi = whoColor(moi),
                    onDismiss = { menuPlus = false },
                    onChoix = { choix ->
                        menuPlus = false
                        when (choix) {
                            0 -> onNewEvent()
                            1 -> onNewAnniv()
                            2 -> joursOrdo(state.jours, moi).let { onSelection(Selection(true, Etat.TRAVAIL, it, it, who = moi)) }
                            3 -> joursEtat(state.jours, moi, Etat.CONGE).let { onSelection(Selection(false, Etat.CONGE, it, it, who = moi)) }
                            4 -> onSelection(Selection(false, Etat.REPOS, emptySet(), emptySet(), echange = true, who = moi))
                            5 -> onNewEvt()
                        }
                    },
                )
                Box(
                    Modifier.padding(start = 6.dp).size(40.dp).clip(CircleShape).clickable { onReglages() },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.Settings, "Réglages", tint = Muted) }
            }
            UpdateBanner(upd)
            state.error?.let {
                Text("⚠ $it", color = Red, fontSize = 12.sp, maxLines = 1, modifier = Modifier.padding(horizontal = 16.dp))
            }

            // Titre (hauteur fixe : rien ne bouge en changeant de mois ou de semaine)
            val lunAuj = lundi(today)
            val estCourant = if (vueSemaine) semaine == lunAuj else estMoisCourant
            var choixSemaine by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
            val precedent = { if (vueSemaine) onSemaine(semaine.minusWeeks(1)) else onMois(mois.minusMonths(1)) }
            val suivant = { if (vueSemaine) onSemaine(semaine.plusWeeks(1)) else onMois(mois.plusMonths(1)) }
            Row(
                Modifier.fillMaxWidth().height(52.dp).padding(start = 18.dp, end = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (vueSemaine) {
                    val fin = semaine.plusDays(6)
                    Text(
                        "${semaine.dayOfMonth}" + (if (fin.month != semaine.month) " ${MOIS[semaine.monthValue - 1].take(4)}." else "") +
                            " – ${fin.dayOfMonth} ${MOIS[fin.monthValue - 1].take(4)}.",
                        color = Encre, fontWeight = FontWeight.Black, fontSize = 22.sp, maxLines = 1,
                        modifier = Modifier.weight(1f).clickable { choixSemaine = true },
                    )
                } else {
                    Text(
                        MOIS[mois.monthValue - 1].replaceFirstChar { it.uppercase() },
                        color = Encre, fontWeight = FontWeight.Black, fontSize = 26.sp, maxLines = 1,
                    )
                    Text(
                        " ${mois.year}", color = Muted.copy(alpha = 0.55f), fontWeight = FontWeight.Bold, fontSize = 26.sp,
                        maxLines = 1, modifier = Modifier.weight(1f),
                    )
                }
                Box(
                    Modifier.padding(end = 6.dp).alpha(if (estCourant) 0f else 1f).clip(RoundedCornerShape(50))
                        .background(Yellow)
                        .clickable(enabled = !estCourant) { if (vueSemaine) onSemaine(lunAuj) else onMois(YearMonth.from(today)) }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                ) { Text("Auj.", color = Sombre, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
                RondBouton({ precedent() }) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Précédent", tint = Encre)
                }
                Spacer(Modifier.width(6.dp))
                RondBouton({ suivant() }) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Suivant", tint = Encre)
                }
            }
            if (choixSemaine) ChoixSemaine(semaine, onDismiss = { choixSemaine = false }) { onSemaine(lundi(it)); choixSemaine = false }

            // Jours de la semaine
            if (!vueSemaine) Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp)) {
                JOURS_COURTS.forEachIndexed { i, l ->
                    Text(
                        l, color = if (i >= 5) Yellow.copy(alpha = 0.7f) else Muted.copy(alpha = 0.7f),
                        fontSize = 12.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // Calendrier : 6 semaines, remplit l'écran ; glisser pour changer de mois
            Box(
                Modifier.weight(1f).fillMaxWidth().padding(start = 6.dp, end = 6.dp, bottom = 6.dp).pointerInput(mois, semaine, vueSemaine) {
                    var total = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { total = 0f },
                        onDragEnd = {
                            if (total > 120f) precedent()
                            else if (total < -120f) suivant()
                        },
                    ) { _, d -> total += d }
                },
            ) {
                if (vueSemaine) AnimatedContent(
                    targetState = semaine,
                    transitionSpec = {
                        val dir = if (targetState > initialState) 1 else -1
                        (slideInHorizontally { it * dir } + fadeIn()) togetherWith
                            (slideOutHorizontally { -it * dir } + fadeOut())
                    },
                    modifier = Modifier.fillMaxSize(),
                    label = "semaine",
                ) { l -> VueSemaine(state, l, today, parJour, selection?.jours, clicJour, clicLong) }
                else AnimatedContent(
                    targetState = mois,
                    transitionSpec = {
                        val dir = if (targetState > initialState) 1 else -1
                        (slideInHorizontally { it * dir } + fadeIn()) togetherWith
                            (slideOutHorizontally { -it * dir } + fadeOut())
                    },
                    modifier = Modifier.fillMaxSize(),
                    label = "mois",
                ) { m -> Grille(state, m, today, parJour, selection?.jours, clicJour, clicLong) }
            }
            if (selection != null) BarreSelection(state, moi, selection, onSelection, onValider) { menuSel = true }
        }
    }
}

@Composable
private fun RondBouton(onClick: () -> Unit, content: @Composable () -> Unit) = Box(
    Modifier.size(38.dp).clip(CircleShape).background(Navy3).clickable { onClick() },
    contentAlignment = Alignment.Center,
) { content() }

@Composable
private fun Grille(
    state: AgendaState,
    mois: YearMonth,
    today: LocalDate,
    parJour: Map<LocalDate, List<Evenement>>,
    choisis: Set<LocalDate>?,
    onDay: (LocalDate) -> Unit,
    onLong: (LocalDate) -> Unit,
) {
    val debut = lundi(mois.atDay(1))
    Column(Modifier.fillMaxSize()) {
        repeat(6) { s ->
            Row(Modifier.fillMaxWidth().weight(1f)) {
                repeat(7) { j ->
                    val d = debut.plusDays((s * 7 + j).toLong())
                    Case(
                        state, d, d.month == mois.month, d == today, parJour[d].orEmpty(), choisis?.contains(d),
                        Modifier.weight(1f).fillMaxHeight().padding(1.5.dp), { onLong(d) },
                    ) { onDay(d) }
                }
            }
        }
    }
}

val BleuRemplacement: Color get() = Theme.remplacement

@Composable
private fun Case(
    state: AgendaState,
    d: LocalDate,
    dansLeMois: Boolean,
    aujourdhui: Boolean,
    evts: List<Evenement>,
    choisi: Boolean?,
    modifier: Modifier,
    onLong: () -> Unit,
    onClick: () -> Unit,
) {
    val fond = if (state.enfants.presents(d)) FondEnfants else Navy2
    BoxWithConstraints(
        modifier.alpha(if (dansLeMois || choisi == true) 1f else 0.3f).clip(RoundedCornerShape(10.dp)).background(fond)
            .then(
                when {
                    choisi == true -> Modifier.border(2.5.dp, Yellow, RoundedCornerShape(10.dp))
                    aujourdhui -> Modifier.border(1.dp, Theme.aujourdhui, RoundedCornerShape(10.dp))
                    else -> Modifier
                }
            )
            .combinedClickable(onClick = onClick, onLongClick = onLong).padding(3.dp),
    ) {
        val gap = 3.dp
        val slot = minOf((maxWidth - gap) / 2, 26.dp)
        val barre = 17.dp
        val place = maxHeight - 22.dp - gap - slot - gap
        val lignes = (place / (barre + 2.dp)).toInt().coerceIn(0, 3)
        if (vacances(d) != null) Box(
            Modifier.align(Alignment.TopCenter).fillMaxWidth(0.6f).height(2.dp).clip(RoundedCornerShape(1.dp))
                .background(CouleurVacances),
        )
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(22.dp).clip(CircleShape)
                    .then(if (ferie(d) != null) Modifier.border(1.5.dp, CouleurFerie, CircleShape) else Modifier),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "${d.dayOfMonth}", fontSize = 12.sp, fontWeight = FontWeight.Black, style = Serre,
                    textAlign = TextAlign.Center,
                    color = when { ferie(d) != null -> CouleurFerie; else -> Encre },
                )
            }
            Spacer(Modifier.height(gap))
            // Ligne des repos : Thomas à gauche, Cindy à droite
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                Who.entries.forEach { w -> Emplacement(state.vu(w, d), whoColor(w), slot) }
            }
            // Rdv et évènements, une ligne chacun
            val barres = listOfNotNull(moisEnsemble(state.couple, d)?.let { "❤️ ${texteEnsemble(it)}" to CouleurCouple }) +
                anniversairesDu(state.anniversaires, d).map { "🎂 ${it.nom}" to CouleurAnniv } +
                evts.map { e -> e.titre.ifBlank { "Rdv" } to pourColor(e.pour) }
            if (lignes > 0 && barres.isNotEmpty()) {
                Spacer(Modifier.height(gap))
                val montres = if (barres.size > lignes) barres.take(lignes - 1) else barres
                montres.forEach { (t, c) -> Barre(t, c, barre) }
                if (barres.size > lignes) Barre("+${barres.size - montres.size}", Muted, barre)
            }
        }
    }
}

/** Repos/congé (carré plein), sinon remplacement (petit carré bleu) et heure sup. */
@Composable
private fun Emplacement(v: JourVu, couleur: Color, taille: androidx.compose.ui.unit.Dp) = Box(
    Modifier.size(taille), contentAlignment = Alignment.Center,
) {
    val code = when (v.etat) {
        Etat.CONGE -> "CP"; Etat.RECUP -> "RC"; Etat.FRAC -> "FR"; else -> ""
    }
    when {
        v.etat.off -> Box(
            Modifier.fillMaxSize().clip(RoundedCornerShape(6.dp)).background(couleur),
            contentAlignment = Alignment.Center,
        ) { if (code.isNotEmpty()) Text(code, color = Sombre, fontSize = 10.sp, fontWeight = FontWeight.Black, style = Serre) }

        v.remplacement.isNotBlank() -> Box(
            Modifier.size(taille * 0.62f).clip(RoundedCornerShape(4.dp)).background(BleuRemplacement),
            contentAlignment = Alignment.Center,
        ) { if (v.heureSup) Text("+1", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Black, style = Serre) }

        v.journeeSup -> Box(
            Modifier.fillMaxSize().clip(RoundedCornerShape(6.dp)).border(1.5.dp, couleur, RoundedCornerShape(6.dp)),
            contentAlignment = Alignment.Center,
        ) { Text(if (v.heureSup) "JS+" else "JS", color = couleur, fontSize = 9.sp, fontWeight = FontWeight.Black, style = Serre) }

        v.heureSup -> Text("+1", color = couleur, fontSize = 11.sp, fontWeight = FontWeight.Black, style = Serre)
    }
}

@Composable
private fun Barre(texte: String, couleur: Color, hauteur: androidx.compose.ui.unit.Dp) = Box(
    Modifier.fillMaxWidth().padding(bottom = 2.dp).height(hauteur).clip(RoundedCornerShape(4.dp)).background(couleur)
        .padding(horizontal = 3.dp),
    contentAlignment = Alignment.CenterStart,
) {
    Text(texte, color = Sombre, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Clip, style = Serre)
}

@Composable
private fun BarreSelection(
    state: AgendaState,
    moi: Who,
    sel: Selection,
    onSelection: (Selection?) -> Unit,
    onValider: (Selection) -> Unit,
    onAjouter: () -> Unit,
) = Column(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)).background(Navy3)
        .padding(horizontal = 16.dp, vertical = 12.dp),
) {
    if (sel.libre) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${sel.jours.size} jour${if (sel.jours.size > 1) "s" else ""}", color = Encre, fontWeight = FontWeight.Black, fontSize = 17.sp, modifier = Modifier.weight(1f))
            androidx.compose.material3.TextButton(onClick = { onSelection(null) }) { Text("Annuler", color = Muted) }
            androidx.compose.material3.Button(onClick = onAjouter) { Text("Ajouter…", fontWeight = FontWeight.Bold) }
        }
        return@Column
    }
    // Pour qui (congés)
    if (!sel.ordo && !sel.echange) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Who.entries.forEach { w ->
                Choix(w.label, sel.who == w, whoColor(w)) {
                    if (w != sel.who) {
                        val a = if (sel.echange) emptySet() else joursEtat(state.jours, w, sel.etat)
                        onSelection(sel.copy(who = w, avant = a, jours = a))
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
    }
    if (!sel.ordo && !sel.echange) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(Etat.CONGE, Etat.RECUP, Etat.FRAC).forEach { e ->
                Choix(e.label, sel.etat == e, whoColor(sel.who)) {
                    val a = joursEtat(state.jours, sel.who, e)
                    onSelection(sel.copy(etat = e, avant = a, jours = a))
                }
            }
        }
        Spacer(Modifier.height(10.dp))
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        val court = { d: LocalDate -> "${JOURS_LONGS[d.dayOfWeek.value - 1].take(3)}. ${d.dayOfMonth}" }
        val texte = when {
            sel.echange -> {
                val l = sel.jours.sorted()
                val noms = when (sel.qui.size) { 0 -> ""; 1 -> sel.qui.first().label + " · "; else -> "Les deux · " }
                when (l.size) {
                    0 -> "Touche un repos"
                    1 -> "$noms${court(l[0])} ⇄ …"
                    else -> "$noms${court(l[0])} ⇄ ${court(l[1])}"
                }
            }
            sel.ordo -> "Ordo · ${sel.jours.size} j"
            else -> "${sel.etat.label} · ${sel.jours.size} j"
        }
        Text(texte, color = Encre, fontWeight = FontWeight.Black, fontSize = 17.sp, modifier = Modifier.weight(1f))
        androidx.compose.material3.TextButton(onClick = { onSelection(null) }) { Text("Annuler", color = Muted) }
        androidx.compose.material3.Button(onClick = { onValider(sel) }, enabled = !sel.echange || sel.jours.size == 2) { Text("Valider", fontWeight = FontWeight.Bold) }
    }
}

@Composable
fun LigneEvenement(e: Evenement, showDate: Boolean, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(14.dp)).background(Navy2)
        .clickable { onClick() }.padding(horizontal = 12.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    if (showDate) {
        Column(Modifier.width(52.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("${e.date.dayOfMonth}", color = Encre, fontWeight = FontWeight.Black, fontSize = 20.sp)
            Text(
                JOURS_LONGS[e.date.dayOfWeek.value - 1].take(3) + " " + MOIS[e.date.monthValue - 1].take(3) +
                    (if (e.date.year != LocalDate.now().year) " ${e.date.year % 100}" else ""),
                color = Muted, fontSize = 10.sp, maxLines = 1,
            )
        }
        Spacer(Modifier.width(10.dp))
    }
    Box(Modifier.width(4.dp).height(36.dp).clip(RoundedCornerShape(2.dp)).background(if (e.estEvt) CouleurEvt else pourColor(e.pour)))
    Spacer(Modifier.width(10.dp))
    Column(Modifier.weight(1f)) {
        Text(
            e.titre.ifBlank { if (e.estEvt) "Évènement" else "Rdv" }, color = Encre, fontWeight = FontWeight.Bold, fontSize = 15.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Text(
            buildString {
                append(
                    when {
                        e.estEvt && e.fin != null && e.fin.isAfter(e.date) ->
                            "Du ${e.date.dayOfMonth} ${MOIS[e.date.monthValue - 1].take(4)}. au ${e.fin.dayOfMonth} ${MOIS[e.fin.monthValue - 1].take(4)}."
                        e.estEvt -> "Évènement"
                        e.journee -> "Journée"
                        else -> e.heure.replace(":", "h")
                    }
                )
                append(" · ").append(pourLabel(e.pour))
                if (e.prive) append(" · 🔒")
                if (e.rappel >= 0) append(" · 🔔")
            },
            color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Feuille « Ajouter » : grandes tuiles colorées. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun MenuAjout(couleurMoi: Color, onDismiss: () -> Unit, onChoix: (Int) -> Unit) {
    val etat = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = etat,
        containerColor = Navy2,
        dragHandle = {
            Box(Modifier.padding(top = 10.dp, bottom = 6.dp).size(width = 40.dp, height = 4.dp).clip(CircleShape).background(Muted.copy(alpha = 0.5f)))
        },
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 28.dp)) {
            Text(
                "Ajouter", color = Encre, fontWeight = FontWeight.Black, fontSize = 22.sp,
                modifier = Modifier.padding(start = 4.dp, bottom = 14.dp),
            )
            val tuiles = listOf(
                Triple(R.drawable.ajout_rdv, "Rdv", Color(0xFF2E86A8)),
                Triple(R.drawable.ajout_anniv, "Anniversaire", Color(0xFF9A58B0)),
                Triple(R.drawable.ajout_ordo, "Ordo", Color(0xFF4469B8)),
                Triple(R.drawable.ajout_conges, "Congés", Color(0xFF2E9283)),
                Triple(R.drawable.ajout_echange, "Échanger\nun repos", Color(0xFF3F9670)),
                Triple(R.drawable.ajout_evt, "Évènement", Color(0xFFD9706F)),
            )
            for (ligne in listOf(listOf(0, 5), listOf(1, 2), listOf(3, 4))) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ligne.forEach { i -> Tuile(tuiles[i], Modifier.weight(1f).height(116.dp), large = false) { onChoix(i) } }
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}

@Composable
private fun Tuile(t: Triple<Int, String, Color>, modifier: Modifier, large: Boolean, onClick: () -> Unit) {
    val (icone, titre, couleur) = t
    val forme = RoundedCornerShape(20.dp)
    val contenu: @Composable () -> Unit = {
        androidx.compose.foundation.Image(
            androidx.compose.ui.res.painterResource(icone), null,
            Modifier.size(if (large) 54.dp else 50.dp).clip(RoundedCornerShape(14.dp)),
        )
    }
    if (large) Row(
        modifier.clip(forme).background(Brush.horizontalGradient(listOf(couleur.copy(alpha = 0.28f), Navy3)))
            .border(1.dp, couleur.copy(alpha = 0.45f), forme).clickable { onClick() }.padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        contenu()
        Spacer(Modifier.width(14.dp))
        Text(titre, color = Encre, fontWeight = FontWeight.Black, fontSize = 18.sp)
    } else Column(
        modifier.clip(forme).background(Brush.verticalGradient(listOf(couleur.copy(alpha = 0.22f), Navy3)))
            .border(1.dp, couleur.copy(alpha = 0.4f), forme).clickable { onClick() }.padding(14.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        contenu()
        Text(titre, color = Encre, fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 17.sp)
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun ChoixSemaine(semaine: LocalDate, onDismiss: () -> Unit, onOk: (LocalDate) -> Unit) {
    val st = androidx.compose.material3.rememberDatePickerState(
        initialSelectedDateMillis = semaine.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli(),
    )
    androidx.compose.material3.DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = {
                st.selectedDateMillis?.let { onOk(java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneOffset.UTC).toLocalDate()) }
            }) { Text("OK") }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Annuler") } },
    ) { androidx.compose.material3.DatePicker(st, showModeToggle = false) }
}

/** Semaine : une ligne par jour, avec tout en clair. */
@Composable
private fun VueSemaine(
    state: AgendaState,
    lun: LocalDate,
    today: LocalDate,
    parJour: Map<LocalDate, List<Evenement>>,
    choisis: Set<LocalDate>?,
    onDay: (LocalDate) -> Unit,
    onLong: (LocalDate) -> Unit,
) = Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
    for (i in 0..6) {
        val d = lun.plusDays(i.toLong())
        val forme = RoundedCornerShape(14.dp)
        val fond = if (state.enfants.presents(d)) FondEnfants else Navy2
        Row(
            Modifier.weight(1f).fillMaxWidth().clip(forme).background(fond)
                .then(
                    when {
                        choisis?.contains(d) == true -> Modifier.border(2.5.dp, Yellow, forme)
                        d == today -> Modifier.border(1.dp, Theme.aujourdhui, forme)
                        else -> Modifier
                    }
                )
                .combinedClickable(onClick = { onDay(d) }, onLongClick = { onLong(d) }).padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            Column(Modifier.width(40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(JOURS_LONGS[i].take(3), color = if (i >= 5) Yellow else Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text(
                    "${d.dayOfMonth}", fontSize = 20.sp, fontWeight = FontWeight.Black,
                    color = if (ferie(d) != null) CouleurFerie else Encre,
                )
            }
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                // Ligne des états : repos, congés, Ordo, heure sup
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Who.entries.forEach { w ->
                        val v = state.vu(w, d)
                        val c = whoColor(w)
                        val texte = buildList {
                            if (v.etat.off) add(v.etat.label)
                            if (v.journeeSup) add("J. supp")
                            if (v.remplacement.isNotBlank()) add(v.remplacement)
                            if (v.heureSup) add("+1h")
                        }
                        if (texte.isNotEmpty()) Text(
                            "${w.label} · ${texte.joinToString(" · ")}",
                            color = if (v.etat.off) Sombre else Encre, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                            modifier = Modifier.clip(RoundedCornerShape(6.dp))
                                .background(if (v.etat.off) c else if (v.remplacement.isNotBlank()) BleuRemplacement.copy(alpha = 0.35f) else Navy3)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    vacances(d)?.let {
                        Text("🏖 $it", color = Muted, fontSize = 11.sp, maxLines = 1, modifier = Modifier.padding(start = 2.dp, top = 2.dp))
                    }
                }
                val lignes = buildList {
                    ferie(d)?.let { add("Férié · $it" to CouleurFerie) }
                    moisEnsemble(state.couple, d)?.let { add("❤️ ${texteEnsemble(it)} ensemble" to CouleurCouple) }
                    anniversairesDu(state.anniversaires, d).forEach { a ->
                        add("🎂 ${a.nom}" + (a.age(d.year)?.let { " · $it ans" } ?: "") to CouleurAnniv)
                    }
                    parJour[d].orEmpty().sortedWith(compareBy({ if (it.estEvt) 0 else 1 }, { it.heure })).forEach { e ->
                        val h = if (e.estEvt || e.journee) "" else e.heure.replace(":", "h") + " · "
                        add(h + e.titre.ifBlank { if (e.estEvt) "Évènement" else "Rdv" } to (if (e.estEvt) CouleurEvt else pourColor(e.pour)))
                    }
                }
                lignes.forEach { (t, c) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(width = 3.dp, height = 12.dp).clip(RoundedCornerShape(2.dp)).background(c))
                        Spacer(Modifier.width(5.dp))
                        Text(t, color = Encre, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/** Après une sélection libre : pour qui, puis quoi ajouter. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun MenuSelection(moi: Who, nb: Int, onDismiss: () -> Unit, onAction: (String, Set<Who>) -> Unit) {
    var qui by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(setOf(moi)) }
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Navy2,
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 28.dp)) {
            Text(
                "$nb jour${if (nb > 1) "s" else ""} sélectionné${if (nb > 1) "s" else ""}", color = Encre,
                fontWeight = FontWeight.Black, fontSize = 20.sp, modifier = Modifier.padding(start = 4.dp, bottom = 12.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Who.entries.forEach { w -> Choix(w.label, qui == setOf(w), whoColor(w)) { qui = setOf(w) } }
                Choix("Les deux", qui.size == 2, Yellow) { qui = Who.entries.toSet() }
            }
            Spacer(Modifier.height(14.dp))
            val tuiles: List<Triple<String, Any, Pair<String, Color>>> = listOf(
                Triple("rdv", R.drawable.ajout_rdv, "Rdv" to Color(0xFF2E86A8)),
                Triple("evt", R.drawable.ajout_evt, "Évènement" to Color(0xFFD9706F)),
                Triple("ordo", R.drawable.ajout_ordo, "Ordo" to Color(0xFF4469B8)),
                Triple("conge", R.drawable.ajout_conges, "Congé" to Color(0xFF2E9283)),
                Triple("recup", "↺", "Récup" to Color(0xFF5AA9FF)),
                Triple("frac", "✂", "Frac" to Color(0xFFB57BFF)),
                Triple("repos", "☾", "Repos" to Color(0xFF4CC38A)),
                Triple("travail", "⚒", "Travail" to Color(0xFF8A93A6)),
                Triple("sup", "+1h", "Heure sup" to Color(0xFFFF9F43)),
            )
            tuiles.chunked(3).forEach { ligne ->
                Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ligne.forEach { (cle, icone, nomCouleur) ->
                        val (nom, couleur) = nomCouleur
                        val forme = RoundedCornerShape(18.dp)
                        Column(
                            Modifier.weight(1f).height(92.dp).clip(forme)
                                .background(Brush.verticalGradient(listOf(couleur.copy(alpha = 0.25f), Navy3)))
                                .border(1.dp, couleur.copy(alpha = 0.4f), forme)
                                .clickable { onAction(cle, qui) }.padding(10.dp),
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            if (icone is Int) androidx.compose.foundation.Image(
                                androidx.compose.ui.res.painterResource(icone), null,
                                Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)),
                            ) else Box(
                                Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)).background(couleur),
                                contentAlignment = Alignment.Center,
                            ) { Text(icone as String, color = Color.White, fontWeight = FontWeight.Black, fontSize = 16.sp, style = Serre) }
                            Text(nom, color = Encre, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}
