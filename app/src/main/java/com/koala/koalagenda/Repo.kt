package com.koala.koalagenda

import android.content.Context
import com.google.android.gms.tasks.Task
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.PersistentCacheSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

suspend fun <T> Task<T>.awaitTask(): T = suspendCancellableCoroutine { c ->
    addOnSuccessListener { c.resume(it) }
    addOnFailureListener { c.resumeWithException(it) }
}

data class AgendaState(
    val loaded: Boolean = false,
    val roulements: Map<Who, Roulement> = Who.entries.associateWith { Roulement.parDefaut(it) },
    val jours: Map<String, Jour> = emptyMap(),
    val evenements: List<Evenement> = emptyList(),
    val couleurs: Map<Who, Long> = COULEURS_DEFAUT,
    val enfants: Enfants = Enfants(),
    val anniversaires: List<Anniversaire> = emptyList(),
    val couple: java.time.LocalDate? = null,
    val pending: Boolean = false,
    val error: String? = null,
) {
    fun roulement(w: Who) = roulements[w] ?: Roulement.parDefaut(w)
    fun jour(w: Who, d: java.time.LocalDate) = jours[Jour.idDe(w, d)]
    fun vu(w: Who, d: java.time.LocalDate) = jourVu(roulement(w), jour(w, d), d)
}

/**
 * Données dans Firestore (projet koalagenda), avec cache local illimité :
 * l'appli marche hors ligne, les modifications partent dès que le réseau revient.
 */
class Repo private constructor(private val ctx: Context) {
    private val app: FirebaseApp = FirebaseApp.getApps(ctx).firstOrNull() ?: FirebaseApp.initializeApp(
        ctx,
        FirebaseOptions.Builder()
            .setApiKey("AIzaSyA9jxwhZLXdqrK34hd0fda7XOC0pPi6qH4")
            .setApplicationId("1:390953071877:web:4b3d8aba69b926b2fbf36c")
            .setProjectId("koalagenda")
            .setStorageBucket("koalagenda.firebasestorage.app")
            .setGcmSenderId("390953071877")
            .build(),
    )
    private val auth = FirebaseAuth.getInstance(app)
    private val db = FirebaseFirestore.getInstance(app).apply {
        runCatching {
            firestoreSettings = FirebaseFirestoreSettings.Builder()
                .setLocalCacheSettings(
                    PersistentCacheSettings.newBuilder()
                        .setSizeBytes(FirebaseFirestoreSettings.CACHE_SIZE_UNLIMITED).build()
                ).build()
        }
    }
    private val roulements get() = db.collection("roulements")
    private val jours get() = db.collection("jours")
    private val evenements get() = db.collection("evenements")
    private val prefs = ctx.getSharedPreferences("koalagenda", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(AgendaState())
    val state: StateFlow<AgendaState> = _state
    private val regs = mutableListOf<ListenerRegistration>()
    private val pend = mutableMapOf<String, Boolean>()
    private val charge = mutableSetOf<String>()

    val signedIn get() = auth.currentUser != null

    var moi: Who?
        get() = Who.of(prefs.getString("moi", null))
        set(v) {
            prefs.edit().putString("moi", v?.id).apply()
            runCatching { WidgetStore.sauver(ctx, _state.value, v) }
        }

    suspend fun signIn(email: String, pass: String) {
        auth.signInWithEmailAndPassword(email.trim(), pass).awaitTask()
        listen()
    }

    fun signOut() {
        regs.forEach { it.remove() }; regs.clear()
        pend.clear(); charge.clear()
        auth.signOut()
        _state.value = AgendaState()
    }

    private fun maj(nom: String, pending: Boolean, err: String?, f: (AgendaState) -> AgendaState) {
        pend[nom] = pending
        charge += nom
        val s = f(_state.value)
        _state.value = s.copy(
            loaded = charge.size >= 7,
            pending = pend.values.any { it },
            error = err,
        )
        runCatching { WidgetStore.sauver(ctx, _state.value, moi) }
    }

    fun listen() {
        if (regs.isNotEmpty() || !signedIn) return
        // INCLUDE : être prévenu aussi quand le serveur confirme un envoi
        regs += roulements.addSnapshotListener(MetadataChanges.INCLUDE) { snap, err ->
            if (err != null) { maj("r", false, err.message) { it }; return@addSnapshotListener }
            if (snap == null) return@addSnapshotListener
            val m = snap.documents.mapNotNull { doc -> Who.of(doc.id)?.let { it to Roulement.fromMap(doc.data ?: emptyMap()) } }.toMap()
            // Premier lancement : on enregistre les roulements de départ (seulement d'après le serveur)
            if (!snap.metadata.isFromCache) Who.entries.filter { it !in m }.forEach { w ->
                roulements.document(w.id).set(Roulement.parDefaut(w).toMap())
            }
            maj("r", snap.metadata.hasPendingWrites(), null) { s ->
                s.copy(roulements = Who.entries.associateWith { m[it] ?: Roulement.parDefaut(it) })
            }
        }
        regs += jours.addSnapshotListener(MetadataChanges.INCLUDE) { snap, err ->
            if (err != null) { maj("j", false, err.message) { it }; return@addSnapshotListener }
            if (snap == null) return@addSnapshotListener
            val m = snap.documents.mapNotNull { Jour.fromMap(it.data ?: emptyMap()) }.associateBy { it.id }
            maj("j", snap.metadata.hasPendingWrites(), null) { it.copy(jours = m) }
            planifierTout()
        }
        regs += evenements.addSnapshotListener(MetadataChanges.INCLUDE) { snap, err ->
            if (err != null) { maj("e", false, err.message) { it }; return@addSnapshotListener }
            if (snap == null) return@addSnapshotListener
            val l = snap.documents.mapNotNull { Evenement.fromMap(it.id, it.data ?: emptyMap()) }
            maj("e", snap.metadata.hasPendingWrites(), null) { it.copy(evenements = trierEvenements(l)) }
            planifierTout()
        }
        listenCouleurs()
        listenEnfants()
        listenCouple()
        regs += db.collection("anniversaires").addSnapshotListener(MetadataChanges.INCLUDE) { snap, err ->
            if (err != null) { maj("a", false, err.message) { it }; return@addSnapshotListener }
            if (snap == null) return@addSnapshotListener
            val l = snap.documents.mapNotNull { Anniversaire.fromMap(it.id, it.data ?: emptyMap()) }
                .sortedWith(compareBy({ it.mois }, { it.jour }, { it.nom }))
            maj("a", snap.metadata.hasPendingWrites(), null) { it.copy(anniversaires = l) }
            planifierTout()
        }
    }

    fun saveAnniversaire(a: Anniversaire) {
        db.collection("anniversaires").document(a.id).set(a.toMap())
    }

    fun deleteAnniversaire(a: Anniversaire) {
        db.collection("anniversaires").document(a.id).delete()
    }

    private fun listenCouleurs() {
        regs += db.collection("reglages").document("couleurs").addSnapshotListener(MetadataChanges.INCLUDE) { snap, err ->
            if (err != null) { maj("c", false, err.message) { it }; return@addSnapshotListener }
            val m = Who.entries.associateWith { w ->
                (snap?.get(w.id) as? Number)?.toLong() ?: COULEURS_DEFAUT.getValue(w)
            }
            maj("c", snap?.metadata?.hasPendingWrites() == true, null) { it.copy(couleurs = m) }
        }
    }

    private fun listenEnfants() {
        regs += db.collection("reglages").document("enfants").addSnapshotListener(MetadataChanges.INCLUDE) { snap, err ->
            if (err != null) { maj("k", false, err.message) { it }; return@addSnapshotListener }
            val e = Enfants.fromMap(if (snap?.exists() == true) snap.data else null)
            maj("k", snap?.metadata?.hasPendingWrites() == true, null) { it.copy(enfants = e) }
        }
    }

    private fun listenCouple() {
        regs += db.collection("reglages").document("couple").addSnapshotListener(MetadataChanges.INCLUDE) { snap, err ->
            if (err != null) { maj("cp", false, err.message) { it }; return@addSnapshotListener }
            if (snap == null) return@addSnapshotListener
            // Date donnée au départ : 17 mois le 27/11/2026 → 27/06/2025
            if (!snap.metadata.isFromCache && !snap.exists()) {
                db.collection("reglages").document("couple").set(mapOf("debut" to "2025-06-27", "actif" to true))
            }
            val actif = snap.getBoolean("actif") != false
            val debut = if (!actif) null else (snap.getString("debut") ?: "2025-06-27")
                .let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }
            maj("cp", snap.metadata.hasPendingWrites(), null) { it.copy(couple = debut) }
            planifierTout()
        }
    }

    fun saveCouple(debut: java.time.LocalDate, actif: Boolean) {
        db.collection("reglages").document("couple").set(mapOf("debut" to debut.toString(), "actif" to actif))
    }

    fun saveEnfants(e: Enfants) {
        db.collection("reglages").document("enfants").set(e.toMap())
    }

    fun saveCouleur(w: Who, c: Long) {
        db.collection("reglages").document("couleurs")
            .set(mapOf(w.id to c), com.google.firebase.firestore.SetOptions.merge())
    }

    private fun planifierTout() {
        val m = moi ?: return
        if (!_state.value.loaded) return
        val s = _state.value
        Rappels.planifier(ctx, s.evenements, s.anniversaires, s.couple, m, resumeSemaine(s, m))
    }

    /** Exporte tout l'agenda en JSON (fichier de sauvegarde). */
    fun exporter(): String {
        val s = _state.value
        val o = org.json.JSONObject()
        o.put("version", 1)
        o.put("roulements", org.json.JSONObject().apply { s.roulements.forEach { (w, r) -> put(w.id, org.json.JSONObject(r.toMap())) } })
        o.put("jours", org.json.JSONArray().apply { s.jours.values.forEach { put(org.json.JSONObject(it.toMap())) } })
        o.put("evenements", org.json.JSONArray().apply { s.evenements.forEach { put(org.json.JSONObject(it.toMap()).put("id", it.id)) } })
        o.put("anniversaires", org.json.JSONArray().apply { s.anniversaires.forEach { put(org.json.JSONObject(it.toMap()).put("id", it.id)) } })
        o.put("couleurs", org.json.JSONObject().apply { s.couleurs.forEach { (w, c) -> put(w.id, c) } })
        o.put("enfants", org.json.JSONObject(s.enfants.toMap()))
        o.put("couple", s.couple?.toString() ?: "")
        return o.toString(1)
    }

    private fun jsonVersAny(v: Any?): Any? = when (v) {
        is org.json.JSONObject -> v.keys().asSequence().associateWith { jsonVersAny(v.opt(it)) }
        is org.json.JSONArray -> (0 until v.length()).map { jsonVersAny(v.opt(it)) }
        org.json.JSONObject.NULL -> null
        else -> v
    }

    @Suppress("UNCHECKED_CAST")
    private fun carte(v: Any?) = (jsonVersAny(v) as? Map<String, Any?>) ?: emptyMap()

    /** Restaure une sauvegarde : réécrit chaque élément (ce qui n'est pas dans le fichier est gardé). Renvoie le nombre d'éléments. */
    fun importer(json: String): Int {
        val o = org.json.JSONObject(json)
        var n = 0
        val ecritures = mutableListOf<Pair<com.google.firebase.firestore.DocumentReference, Map<String, Any?>>>()
        o.optJSONObject("roulements")?.let { r -> Who.entries.filter { r.has(it.id) }.forEach { w ->
            ecritures += roulements.document(w.id) to Roulement.fromMap(carte(r.get(w.id))).toMap()
        } }
        o.optJSONArray("jours")?.let { a -> for (i in 0 until a.length()) Jour.fromMap(carte(a.get(i)))?.let { ecritures += jours.document(it.id) to it.toMap() } }
        o.optJSONArray("evenements")?.let { a -> for (i in 0 until a.length()) {
            val m = carte(a.get(i)); val id = m["id"] as? String ?: continue
            Evenement.fromMap(id, m)?.let { ecritures += evenements.document(id) to it.toMap() }
        } }
        o.optJSONArray("anniversaires")?.let { a -> for (i in 0 until a.length()) {
            val m = carte(a.get(i)); val id = m["id"] as? String ?: continue
            Anniversaire.fromMap(id, m)?.let { ecritures += db.collection("anniversaires").document(id) to it.toMap() }
        } }
        o.optJSONObject("couleurs")?.let { c -> ecritures += db.collection("reglages").document("couleurs") to Who.entries.filter { c.has(it.id) }.associate { it.id to c.getLong(it.id) } }
        o.optJSONObject("enfants")?.let { ecritures += db.collection("reglages").document("enfants") to Enfants.fromMap(carte(it)).toMap() }
        o.optString("couple").takeIf { it.isNotBlank() }?.let { ecritures += db.collection("reglages").document("couple") to mapOf("debut" to it, "actif" to true) }
        ecritures.chunked(400).forEach { part ->
            val b = db.batch()
            part.forEach { (ref, data) -> b.set(ref, data) }
            b.commit()
            n += part.size
        }
        return n
    }

    fun replanifierRappels() {
        val m = moi ?: return
        Rappels.planifier(ctx, _state.value.evenements, _state.value.anniversaires, _state.value.couple, m, resumeSemaine(_state.value, m))
    }

    fun saveRoulement(w: Who, r: Roulement) {
        roulements.document(w.id).set(r.toMap())
    }

    fun saveJour(j: Jour) {
        if (j.vide) jours.document(j.id).delete()
        else jours.document(j.id).set(j.copy(majLe = System.currentTimeMillis()).toMap())
    }

    fun saveJours(l: List<Jour>) {
        if (l.isEmpty()) return
        l.chunked(400).forEach { part ->
            val b = db.batch()
            part.forEach { j ->
                if (j.vide) b.delete(jours.document(j.id)) else b.set(jours.document(j.id), j.toMap())
            }
            b.commit()
        }
    }

    fun saveEvenement(e: Evenement) {
        evenements.document(e.id).set(e.copy(majLe = System.currentTimeMillis()).toMap())
    }

    fun deleteEvenement(e: Evenement) {
        evenements.document(e.id).delete()
    }

    companion object {
        @Volatile private var inst: Repo? = null
        fun get(ctx: Context) = inst ?: synchronized(this) { inst ?: Repo(ctx.applicationContext).also { inst = it } }
    }
}

/** Résumé envoyé le dimanche à 19h : la semaine qui suit, pour [w]. Null si rien de prévu à 19h à venir. */
fun resumeSemaine(s: AgendaState, w: Who, maintenant: java.time.LocalDateTime = java.time.LocalDateTime.now()): Pair<java.time.LocalDateTime, String>? {
    var dim = maintenant.toLocalDate()
    while (dim.dayOfWeek != java.time.DayOfWeek.SUNDAY) dim = dim.plusDays(1)
    var quand = dim.atTime(19, 0)
    if (!quand.isAfter(maintenant)) { dim = dim.plusWeeks(1); quand = dim.atTime(19, 0) }
    val jours = (1L..7L).map { dim.plusDays(it) }
    val court = { d: java.time.LocalDate -> JOURS_LONGS[d.dayOfWeek.value - 1].take(3) + "." }
    val vus = jours.associateWith { s.vu(w, it) }
    val parties = mutableListOf<String>()
    vus.filter { it.value.etat == Etat.REPOS }.keys.takeIf { it.isNotEmpty() }?.let { l -> parties += "Repos " + l.joinToString(", ") { court(it) } }
    listOf(Etat.CONGE, Etat.RECUP, Etat.FRAC).forEach { e ->
        vus.filter { it.value.etat == e }.keys.takeIf { it.isNotEmpty() }?.let { l -> parties += e.label + " " + l.joinToString(", ") { court(it) } }
    }
    vus.filter { it.value.remplacement.isNotBlank() }.keys.takeIf { it.isNotEmpty() }?.let { l -> parties += "Ordo " + l.joinToString(", ") { court(it) } }
    vus.filter { it.value.heureSup }.keys.takeIf { it.isNotEmpty() }?.let { l -> parties += "+1h " + l.joinToString(", ") { court(it) } }
    vus.filter { it.value.journeeSup }.keys.takeIf { it.isNotEmpty() }?.let { l -> parties += "J. supp " + l.joinToString(", ") { court(it) } }
    val nbRdv = s.evenements.count { e -> e.visiblePar(w) && e.concerne(w) && jours.any { e.couvre(it) } }
    if (nbRdv > 0) parties += "$nbRdv rdv"
    val communs = jours.filter { d -> Who.entries.all { s.vu(it, d).etat.off } }
    if (communs.isNotEmpty()) parties += "Repos ensemble " + communs.joinToString(", ") { court(it) }
    return quand to parties.joinToString(" · ").ifBlank { "Rien de particulier" }
}
