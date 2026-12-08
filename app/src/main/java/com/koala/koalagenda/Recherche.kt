package com.koala.koalagenda

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.Normalizer
import java.time.LocalDate

private fun simple(s: String) =
    Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase()

@Composable
fun RechercheScreen(
    state: AgendaState,
    moi: Who,
    onEvent: (Evenement) -> Unit,
    onAnniv: (Anniversaire) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler { onBack() }
    var q by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val today = LocalDate.now()
    val mot = simple(q.trim())
    val evts = if (mot.length < 2) emptyList() else state.evenements
        .filter { it.visiblePar(moi) && (simple(it.titre).contains(mot) || simple(it.note).contains(mot)) }
    val aVenir = evts.filter { !it.dernierJour.isBefore(today) }.sortedBy { it.date }
    val passes = evts.filter { it.dernierJour.isBefore(today) }.sortedByDescending { it.date }
    val annivs = if (mot.length < 2) emptyList() else state.anniversaires.filter { simple(it.nom).contains(mot) }

    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
        TopBar("Rechercher", onBack)
        OutlinedTextField(
            q, { q = it }, placeholder = { Text("Dentiste, Léa, vacances…") }, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).focusRequester(focus),
        )
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            if (annivs.isNotEmpty()) {
                Section("Anniversaires")
                annivs.forEach { a -> LigneAnniversaire(a, a.prochain(today), montrerDate = true) { onAnniv(a) } }
            }
            if (aVenir.isNotEmpty()) {
                Section("À venir")
                aVenir.forEach { e -> LigneEvenement(e, showDate = true) { onEvent(e) } }
            }
            if (passes.isNotEmpty()) {
                Section("Passés")
                passes.forEach { e -> LigneEvenement(e, showDate = true) { onEvent(e) } }
            }
            if (mot.length >= 2 && evts.isEmpty() && annivs.isEmpty()) {
                Text("Aucun résultat", color = Muted, fontSize = 14.sp, modifier = Modifier.padding(vertical = 16.dp))
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
