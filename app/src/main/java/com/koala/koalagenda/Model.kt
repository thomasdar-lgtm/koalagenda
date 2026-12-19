package com.koala.koalagenda

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID

enum class Who(val id: String, val label: String) {
    THOMAS("thomas", "Thomas"),
    CINDY("cindy", "Cindy");

    val initiale get() = label.first().toString()

    companion object {
        fun of(id: String?) = entries.firstOrNull { it.id == id }
    }
}

enum class Etat(val id: String, val label: String) {
    TRAVAIL("travail", "Travail"),
    REPOS("repos", "Repos"),
    CONGE("conge", "Congé"),
    RECUP("recup", "Récup"),
    FRAC("frac", "Frac");

    val off get() = this != TRAVAIL

    companion object {
        fun of(id: String?) = entries.firstOrNull { it.id == id }
    }
}

val COULEURS_DEFAUT: Map<Who, Long> = mapOf(Who.THOMAS to 0xFF5AA9FF, Who.CINDY to 0xFFFF7EB6)

val JOURS_COURTS = listOf("L", "M", "M", "J", "V", "S", "D")
val JOURS_LONGS = listOf("lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche")
val MOIS = listOf(
    "janvier", "février", "mars", "avril", "mai", "juin",
    "juillet", "août", "septembre", "octobre", "novembre", "décembre",
)

fun lundi(d: LocalDate): LocalDate = d.minusDays((d.dayOfWeek.value - 1).toLong())

fun fmtJour(d: LocalDate) =
    "${JOURS_LONGS[d.dayOfWeek.value - 1].replaceFirstChar { it.uppercase() }} ${d.dayOfMonth} ${MOIS[d.monthValue - 1]}"

fun fmtCourt(d: LocalDate) = "%02d/%02d/%d".format(d.dayOfMonth, d.monthValue, d.year)

private fun anyToInt(v: Any?): Int? = when (v) {
    is Number -> v.toInt()
    is String -> v.toIntOrNull()
    else -> null
}

private fun anyToLong(v: Any?): Long = when (v) {
    is Number -> v.toLong()
    is String -> v.toLongOrNull() ?: 0L
    else -> 0L
}

private fun anyToDate(v: Any?): LocalDate? = (v as? String)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

private fun anyToIntSet(v: Any?): Set<Int> =
    (v as? List<*>)?.mapNotNull { anyToInt(it) }?.filter { it in 1..7 }?.toSet() ?: emptySet()

/**
 * Roulement d'une personne : jours de repos fixes + un cycle de semaines,
 * chaque semaine du cycle ayant ses jours de repos tournants.
 * Jours : 1 = lundi … 7 = dimanche. [debut] = lundi de la semaine 1 du cycle.
 */
data class Roulement(
    val fixes: Set<Int> = setOf(7),
    val cycle: List<Set<Int>> = emptyList(),
    val debut: LocalDate = LocalDate.of(2026, 11, 16),
    val congesParAn: Int = 25,
) {
    /** Indice (0…n-1) de la semaine du cycle qui contient [d], -1 si pas de cycle. */
    fun semaine(d: LocalDate): Int {
        if (cycle.isEmpty()) return -1
        val semaines = Math.floorDiv(ChronoUnit.DAYS.between(debut, lundi(d)), 7L)
        return Math.floorMod(semaines, cycle.size.toLong()).toInt()
    }

    fun etatAuto(d: LocalDate): Etat {
        val j = d.dayOfWeek.value
        if (j in fixes) return Etat.REPOS
        val i = semaine(d)
        if (i >= 0 && j in cycle[i]) return Etat.REPOS
        return Etat.TRAVAIL
    }

    /** Nouveau roulement où [d] tombe dans la semaine [index] du cycle. */
    fun avecSemaineActuelle(d: LocalDate, index: Int): Roulement =
        copy(debut = lundi(d).minusWeeks(index.toLong()))

    fun toMap(): Map<String, Any> = mapOf(
        "fixes" to fixes.sorted(),
        // Firestore refuse les tableaux dans des tableaux : chaque semaine devient "6" ou "1,4"
        "cycle" to cycle.map { it.sorted().joinToString(",") },
        "debut" to debut.toString(),
        "congesParAn" to congesParAn,
    )

    companion object {
        fun fromMap(m: Map<String, Any?>): Roulement = Roulement(
            fixes = anyToIntSet(m["fixes"]),
            cycle = (m["cycle"] as? List<*>)?.map { w ->
                if (w is String) w.split(",").mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..7 }.toSet()
                else anyToIntSet(w)
            } ?: emptyList(),
            debut = anyToDate(m["debut"]) ?: LocalDate.of(2026, 11, 16),
            congesParAn = anyToInt(m["congesParAn"]) ?: 25,
        )

        /** Roulements donnés au lancement du projet (semaine du 16/11/2026 = semaine 1). */
        fun parDefaut(w: Who): Roulement = when (w) {
            Who.THOMAS -> Roulement(setOf(7), listOf(setOf(6), setOf(5), setOf(4), setOf(1)))
            Who.CINDY -> Roulement(setOf(7), listOf(setOf(1), setOf(2), setOf(6), setOf(5)))
        }
    }
}

/** Garde des enfants une semaine sur deux. [debut] = lundi d'une semaine où ils sont là. */
data class Enfants(val actif: Boolean = true, val debut: LocalDate = LocalDate.of(2026, 11, 16)) {
    fun presents(d: LocalDate): Boolean =
        actif && Math.floorMod(Math.floorDiv(ChronoUnit.DAYS.between(debut, lundi(d)), 7L), 2L) == 0L

    /** Change la semaine de [d] : présents ou non. */
    fun avec(d: LocalDate, presents: Boolean): Enfants =
        copy(debut = if (presents) lundi(d) else lundi(d).plusWeeks(1))

    fun toMap(): Map<String, Any> = mapOf("actif" to actif, "debut" to debut.toString())

    companion object {
        fun fromMap(m: Map<String, Any?>?): Enfants = if (m == null) Enfants() else Enfants(
            actif = m["actif"] != false,
            debut = anyToDate(m["debut"]) ?: LocalDate.of(2026, 11, 16),
        )
    }
}

/** Modification d'un jour précis. [etat] null = on suit le roulement. */
data class Jour(
    val who: Who,
    val date: LocalDate,
    val etat: Etat? = null,
    val heureSup: Boolean = false,
    val remplacement: String = "",
    val note: String = "",
    val majLe: Long = 0,
    /** Jour de repos travaillé en plus (journée supplémentaire). */
    val journeeSup: Boolean = false,
) {
    val id get() = idDe(who, date)
    val vide get() = etat == null && !heureSup && remplacement.isBlank() && note.isBlank() && !journeeSup

    fun toMap(): Map<String, Any> = mapOf(
        "who" to who.id,
        "date" to date.toString(),
        "etat" to (etat?.id ?: ""),
        "heureSup" to heureSup,
        "remplacement" to remplacement.trim(),
        "note" to note.trim(),
        "majLe" to majLe,
        "journeeSup" to journeeSup,
    )

    companion object {
        fun idDe(w: Who, d: LocalDate) = "${w.id}_$d"

        fun fromMap(m: Map<String, Any?>): Jour? {
            val w = Who.of(m["who"] as? String) ?: return null
            val d = anyToDate(m["date"]) ?: return null
            return Jour(
                w, d,
                etat = Etat.of(m["etat"] as? String),
                heureSup = m["heureSup"] == true,
                remplacement = (m["remplacement"] as? String).orEmpty(),
                note = (m["note"] as? String).orEmpty(),
                majLe = anyToLong(m["majLe"]),
                journeeSup = m["journeeSup"] == true,
            )
        }
    }
}

/** Ce qu'affiche le calendrier pour une personne un jour donné. */
data class JourVu(
    val etat: Etat,
    val auto: Boolean,
    val heureSup: Boolean,
    val remplacement: String,
    val note: String,
    val journeeSup: Boolean = false,
)

fun jourVu(r: Roulement, j: Jour?, d: LocalDate): JourVu {
    val auto = r.etatAuto(d)
    val etat = j?.etat ?: auto
    return JourVu(
        etat = etat,
        auto = j?.etat == null,
        heureSup = (j?.heureSup ?: false) && etat == Etat.TRAVAIL,
        remplacement = if (etat == Etat.TRAVAIL) j?.remplacement.orEmpty() else "",
        note = j?.note.orEmpty(),
        journeeSup = (j?.journeeSup ?: false) && etat == Etat.TRAVAIL,
    )
}

/**
 * Pose [etat] sur la période [du]…[au] pour [w].
 * Congé, récup et frac ne se posent que sur les jours travaillés (les repos restent des repos).
 * [etat] null = efface l'état posé (retour au roulement) sur toute la période.
 */
fun poserPeriode(
    r: Roulement,
    jours: Map<String, Jour>,
    w: Who,
    du: LocalDate,
    au: LocalDate,
    etat: Etat?,
    maintenant: Long,
): List<Jour> {
    val (a, b) = if (au.isBefore(du)) au to du else du to au
    val out = mutableListOf<Jour>()
    var d = a
    while (!d.isAfter(b)) {
        val ancien = jours[Jour.idDe(w, d)] ?: Jour(w, d)
        val modifiable = when (etat) {
            null, Etat.TRAVAIL, Etat.REPOS -> true
            else -> r.etatAuto(d) == Etat.TRAVAIL || (ancien.etat != null && ancien.etat != Etat.REPOS)
        }
        if (modifiable && ancien.etat != etat) out += ancien.copy(etat = etat, majLe = maintenant)
        d = d.plusDays(1)
    }
    return out
}

/** Jours de [w] où le remplacement Ordo est posé. */
fun joursOrdo(jours: Map<String, Jour>, w: Who): Set<LocalDate> =
    jours.values.filter { it.who == w && it.remplacement.isNotBlank() }.map { it.date }.toSet()

/** Jours de [w] où [etat] est posé à la main. */
fun joursEtat(jours: Map<String, Jour>, w: Who, etat: Etat): Set<LocalDate> =
    jours.values.filter { it.who == w && it.etat == etat }.map { it.date }.toSet()

/**
 * Sélection multiple Ordo : pose Ordo sur [apres], l'enlève des jours de [avant] désélectionnés.
 * Un jour de repos sélectionné passe en travail (on vient bosser).
 */
fun appliquerOrdo(
    r: Roulement, jours: Map<String, Jour>, w: Who,
    avant: Set<LocalDate>, apres: Set<LocalDate>, maintenant: Long,
): List<Jour> = (avant + apres).sorted().mapNotNull { d ->
    val j = jours[Jour.idDe(w, d)] ?: Jour(w, d)
    val n = if (d in apres) {
        val etat = if ((j.etat ?: r.etatAuto(d)).off) Etat.TRAVAIL else j.etat
        j.copy(remplacement = "Ordo", etat = etat)
    } else j.copy(remplacement = "")
    if (n == j) null else n.copy(majLe = maintenant)
}

/** Sélection multiple congés/récups/fracs : pose [etat] sur [apres], le retire des jours désélectionnés. */
fun appliquerEtat(
    jours: Map<String, Jour>, w: Who, etat: Etat,
    avant: Set<LocalDate>, apres: Set<LocalDate>, maintenant: Long,
): List<Jour> = (avant + apres).sorted().mapNotNull { d ->
    val j = jours[Jour.idDe(w, d)] ?: Jour(w, d)
    val n = if (d in apres) j.copy(etat = etat) else if (j.etat == etat) j.copy(etat = null) else j
    if (n == j) null else n.copy(majLe = maintenant)
}

/**
 * Échange de repos entre deux jours : le jour de repos passe en travail, le jour travaillé passe en repos.
 * null si les deux jours sont du même type (rien à échanger).
 */
fun echangerRepos(r: Roulement, jours: Map<String, Jour>, w: Who, a: LocalDate, b: LocalDate, maintenant: Long): List<Jour>? {
    val ja = jours[Jour.idDe(w, a)] ?: Jour(w, a)
    val jb = jours[Jour.idDe(w, b)] ?: Jour(w, b)
    val offA = (ja.etat ?: r.etatAuto(a)).off
    val offB = (jb.etat ?: r.etatAuto(b)).off
    if (offA == offB) return null
    fun vers(j: Jour, cible: Etat): Jour {
        val etat = if (r.etatAuto(j.date) == cible) null else cible
        return j.copy(etat = etat, remplacement = if (cible == Etat.TRAVAIL) j.remplacement else "", heureSup = if (cible == Etat.TRAVAIL) j.heureSup else false, majLe = maintenant)
    }
    return if (offA) listOf(vers(ja, Etat.TRAVAIL), vers(jb, Etat.REPOS)) else listOf(vers(ja, Etat.REPOS), vers(jb, Etat.TRAVAIL))
}

data class Compteur(
    val conges: Int = 0,
    val recups: Int = 0,
    val fracs: Int = 0,
    val heuresSup: Int = 0,
    val remplacements: List<Pair<LocalDate, String>> = emptyList(),
    val journeesSup: Int = 0,
)

/** Par mois (0 = janvier) : nombre d'Ordo et d'heures sup de [w] l'année [annee]. */
fun statsMois(jours: Collection<Jour>, w: Who, annee: Int): Pair<IntArray, IntArray> {
    val ordo = IntArray(12); val sup = IntArray(12)
    jours.filter { it.who == w && it.date.year == annee && (it.etat == null || it.etat == Etat.TRAVAIL) }.forEach {
        if (it.remplacement.isNotBlank()) ordo[it.date.monthValue - 1]++
        if (it.heureSup) sup[it.date.monthValue - 1]++
    }
    return ordo to sup
}

fun compter(jours: Collection<Jour>, w: Who, annee: Int): Compteur =
    compter(jours, w, LocalDate.of(annee, 1, 1), LocalDate.of(annee, 12, 31))

/** Compteurs de [w] du [du] au [au] inclus. */
fun compter(jours: Collection<Jour>, w: Who, du: LocalDate, au: LocalDate): Compteur {
    val miens = jours.filter { it.who == w && !it.date.isBefore(du) && !it.date.isAfter(au) }
    return Compteur(
        journeesSup = miens.count { it.journeeSup && it.etat == Etat.TRAVAIL },
        conges = miens.count { it.etat == Etat.CONGE },
        recups = miens.count { it.etat == Etat.RECUP },
        fracs = miens.count { it.etat == Etat.FRAC },
        heuresSup = miens.count { it.heureSup && (it.etat == null || it.etat == Etat.TRAVAIL) },
        remplacements = miens
            .filter { it.remplacement.isNotBlank() && (it.etat == null || it.etat == Etat.TRAVAIL) }
            .sortedBy { it.date }
            .map { it.date to it.remplacement },
    )
}

/** Rappel : minutes avant l'évènement (-1 = aucun). */
val RAPPELS = listOf(-1 to "Aucun", 0 to "À l'heure", 15 to "15 min", 60 to "1 h", 120 to "2 h", 1440 to "La veille")

data class Evenement(
    val id: String = UUID.randomUUID().toString(),
    val titre: String = "",
    val date: LocalDate = LocalDate.now(),
    val heure: String = "",
    val pour: String = "deux",
    val prive: Boolean = false,
    val auteur: String = "",
    val rappel: Int = 60,
    val note: String = "",
    val majLe: Long = 0,
    /** Dernier jour pour un évènement sur plusieurs jours (null = un seul jour). */
    val fin: LocalDate? = null,
    /** "rdv" ou "evt" (évènement, sans heure, sur un ou plusieurs jours). */
    val type: String = "rdv",
) {
    val journee get() = heure.isBlank()
    val estEvt get() = type == "evt"
    val dernierJour: LocalDate get() = fin?.takeIf { it.isAfter(date) } ?: date
    fun couvre(d: LocalDate) = !d.isBefore(date) && !d.isAfter(dernierJour)

    fun visiblePar(moi: Who) = !prive || auteur == moi.id
    fun concerne(moi: Who) = pour == "deux" || pour == moi.id

    fun heureLocale(): LocalTime? = runCatching { LocalTime.parse(heure) }.getOrNull()

    /** Moment du rappel (ms), null si aucun. Journée entière : référence à 9h. */
    fun rappelA(zone: ZoneId = ZoneId.systemDefault()): Long? {
        if (rappel < 0) return null
        val t = heureLocale() ?: LocalTime.of(9, 0)
        return LocalDateTime.of(date, t).minusMinutes(rappel.toLong()).atZone(zone).toInstant().toEpochMilli()
    }

    fun toMap(): Map<String, Any> = mapOf(
        "titre" to titre.trim(),
        "date" to date.toString(),
        "heure" to heure,
        "pour" to pour,
        "prive" to prive,
        "auteur" to auteur,
        "rappel" to rappel,
        "note" to note.trim(),
        "majLe" to majLe,
        "fin" to (fin?.toString() ?: ""),
        "type" to type,
    )

    companion object {
        fun fromMap(id: String, m: Map<String, Any?>): Evenement? {
            val d = anyToDate(m["date"]) ?: return null
            return Evenement(
                id = id,
                titre = (m["titre"] as? String).orEmpty(),
                date = d,
                heure = (m["heure"] as? String).orEmpty(),
                pour = (m["pour"] as? String) ?: "deux",
                prive = m["prive"] == true,
                auteur = (m["auteur"] as? String).orEmpty(),
                rappel = anyToInt(m["rappel"]) ?: -1,
                note = (m["note"] as? String).orEmpty(),
                majLe = anyToLong(m["majLe"]),
                fin = anyToDate(m["fin"]),
                type = (m["type"] as? String) ?: "rdv",
            )
        }
    }
}

/** Trie : journées entières d'abord, puis par heure. */
fun trierEvenements(l: List<Evenement>) =
    l.sortedWith(compareBy({ it.date }, { if (it.estEvt) 0 else 1 }, { if (it.journee) "" else it.heure }, { it.titre }))

/** Dimanche de Pâques (algorithme de Meeus). */
fun paques(annee: Int): LocalDate {
    val a = annee % 19; val b = annee / 100; val c = annee % 100
    val d = b / 4; val e = b % 4; val f = (b + 8) / 25; val g = (b - f + 1) / 3
    val h = (19 * a + b - d - g + 15) % 30; val i = c / 4; val k = c % 4
    val l = (32 + 2 * e + 2 * i - h - k) % 7; val m = (a + 11 * h + 22 * l) / 451
    val mois = (h + l - 7 * m + 114) / 31; val jour = (h + l - 7 * m + 114) % 31 + 1
    return LocalDate.of(annee, mois, jour)
}

private val cacheFeries = java.util.concurrent.ConcurrentHashMap<Int, Map<LocalDate, String>>()

fun feries(annee: Int): Map<LocalDate, String> = cacheFeries.getOrPut(annee) {
    val p = paques(annee)
    mapOf(
        LocalDate.of(annee, 1, 1) to "Jour de l'an",
        p.plusDays(1) to "Lundi de Pâques",
        LocalDate.of(annee, 5, 1) to "Fête du Travail",
        LocalDate.of(annee, 5, 8) to "Victoire 1945",
        p.plusDays(39) to "Ascension",
        p.plusDays(50) to "Lundi de Pentecôte",
        LocalDate.of(annee, 7, 14) to "Fête nationale",
        LocalDate.of(annee, 8, 15) to "Assomption",
        LocalDate.of(annee, 11, 1) to "Toussaint",
        LocalDate.of(annee, 11, 11) to "Armistice",
        LocalDate.of(annee, 12, 25) to "Noël",
    )
}

fun ferie(d: LocalDate): String? = feries(d.year)[d]

/** Anniversaire : revient chaque année. [annee] facultative (0 = inconnue) pour afficher l'âge. */
data class Anniversaire(
    val id: String = UUID.randomUUID().toString(),
    val nom: String = "",
    val mois: Int = 1,
    val jour: Int = 1,
    val annee: Int = 0,
) {
    /** Date de l'anniversaire l'année [an] (29 février → 28 février les années non bissextiles). */
    fun dateEn(an: Int): LocalDate {
        val ym = java.time.YearMonth.of(an, mois)
        return ym.atDay(minOf(jour, ym.lengthOfMonth()))
    }

    fun age(an: Int): Int? = if (annee > 0 && an >= annee) an - annee else null

    /** Prochaine occurrence à partir de [d] (incluse). */
    fun prochain(d: LocalDate): LocalDate = dateEn(d.year).let { if (it.isBefore(d)) dateEn(d.year + 1) else it }

    fun toMap(): Map<String, Any> = mapOf("nom" to nom.trim(), "mois" to mois, "jour" to jour, "annee" to annee)

    companion object {
        fun valide(jour: Int, mois: Int): Boolean =
            mois in 1..12 && jour in 1..java.time.YearMonth.of(2024, mois).lengthOfMonth()

        fun fromMap(id: String, m: Map<String, Any?>): Anniversaire? {
            val mo = (m["mois"] as? Number)?.toInt() ?: return null
            val j = (m["jour"] as? Number)?.toInt() ?: return null
            if (!valide(j, mo)) return null
            return Anniversaire(id, (m["nom"] as? String).orEmpty(), mo, j, (m["annee"] as? Number)?.toInt() ?: 0)
        }
    }
}

fun anniversairesDu(l: List<Anniversaire>, d: LocalDate): List<Anniversaire> = l.filter { it.dateEn(d.year) == d }

/** Mois-anniversaire du couple : le même jour chaque mois depuis [debut]. Null si ce n'est pas le jour. */
fun moisEnsemble(debut: LocalDate?, d: LocalDate): Int? {
    if (debut == null || !d.isAfter(debut)) return null
    val ym = java.time.YearMonth.from(d)
    if (d.dayOfMonth != minOf(debut.dayOfMonth, ym.lengthOfMonth())) return null
    val n = ChronoUnit.MONTHS.between(java.time.YearMonth.from(debut), ym).toInt()
    return if (n > 0) n else null
}

fun texteEnsemble(n: Int): String = when {
    n % 12 == 0 -> "${n / 12} an${if (n / 12 > 1) "s" else ""}"
    else -> "$n mois"
}

/** Prochain mois-anniversaire à partir de [d] (inclus). */
fun prochainMoisEnsemble(debut: LocalDate, d: LocalDate): LocalDate {
    var x = d
    repeat(32) { if (moisEnsemble(debut, x) != null) return x; x = x.plusDays(1) }
    return x
}

/** Vacances scolaires zone A (académie de Bordeaux) : du premier au dernier jour sans classe. */
private val VACANCES = listOf(
    Triple("2025-10-18", "2025-11-02", "Toussaint"),
    Triple("2025-12-20", "2026-01-04", "Noël"),
    Triple("2026-02-07", "2026-02-22", "Hiver"),
    Triple("2026-04-04", "2026-04-19", "Printemps"),
    Triple("2026-07-04", "2026-08-31", "Été"),
    Triple("2026-10-17", "2026-11-01", "Toussaint"),
    Triple("2026-12-19", "2027-01-03", "Noël"),
    Triple("2027-02-13", "2027-02-28", "Hiver"),
    Triple("2027-04-10", "2027-04-25", "Printemps"),
    Triple("2027-07-03", "2027-08-31", "Été"),
).map { (a, b, n) -> Triple(LocalDate.parse(a), LocalDate.parse(b), n) }

fun vacances(d: LocalDate): String? = VACANCES.firstOrNull { !d.isBefore(it.first) && !d.isAfter(it.second) }?.third
