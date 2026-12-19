package com.koala.koalagenda

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class ModelTest {
    private fun d(s: String) = LocalDate.parse(s)
    private val thomas = Roulement.parDefaut(Who.THOMAS)
    private val cindy = Roulement.parDefaut(Who.CINDY)

    private fun reposDeLaSemaine(r: Roulement, lundi: String): List<Int> {
        val l = d(lundi)
        return (0..6).map { l.plusDays(it.toLong()) }.filter { r.etatAuto(it) == Etat.REPOS }.map { it.dayOfWeek.value }
    }

    @Test fun roulementThomas() {
        assertEquals(listOf(6, 7), reposDeLaSemaine(thomas, "2026-11-16")) // samedi
        assertEquals(listOf(5, 7), reposDeLaSemaine(thomas, "2026-11-23")) // vendredi
        assertEquals(listOf(4, 7), reposDeLaSemaine(thomas, "2026-11-30")) // jeudi
        assertEquals(listOf(1, 7), reposDeLaSemaine(thomas, "2026-12-07")) // lundi
        assertEquals(listOf(6, 7), reposDeLaSemaine(thomas, "2026-12-14")) // on reprend
        assertEquals(listOf(1, 7), reposDeLaSemaine(thomas, "2026-11-09")) // semaine d'avant
        assertEquals(listOf(4, 7), reposDeLaSemaine(thomas, "2026-11-02"))
    }

    @Test fun roulementCindy() {
        assertEquals(listOf(1, 7), reposDeLaSemaine(cindy, "2026-11-16"))
        assertEquals(listOf(2, 7), reposDeLaSemaine(cindy, "2026-11-23"))
        assertEquals(listOf(6, 7), reposDeLaSemaine(cindy, "2026-11-30"))
        assertEquals(listOf(5, 7), reposDeLaSemaine(cindy, "2026-12-07"))
        assertEquals(listOf(1, 7), reposDeLaSemaine(cindy, "2026-12-14"))
    }

    @Test fun semaineActuelle() {
        val r = thomas.avecSemaineActuelle(d("2026-11-19"), 2)
        assertEquals(listOf(4, 7), reposDeLaSemaine(r, "2026-11-16"))
        assertEquals(listOf(1, 7), reposDeLaSemaine(r, "2026-11-23"))
    }

    @Test fun allerRetourMap() {
        assertEquals(thomas, Roulement.fromMap(thomas.toMap()))
        val j = Jour(Who.CINDY, d("2026-12-01"), Etat.RECUP, true, "ordo", "x", 5)
        assertEquals(j, Jour.fromMap(j.toMap()))
        val e = Evenement("a", "Dentiste", d("2026-12-02"), "14:30", "thomas", true, "thomas", 60, "", 1)
        assertEquals(e, Evenement.fromMap("a", e.toMap()))
    }

    @Test fun pasDeTableauDansUnTableau() {
        // Firestore plante si une liste contient une liste
        listOf(thomas, cindy, Roulement(cycle = listOf(emptySet(), setOf(1, 4)))).forEach { r ->
            r.toMap().values.filterIsInstance<List<*>>().forEach { l -> assertTrue(l.none { it is List<*> }) }
            assertEquals(r, Roulement.fromMap(r.toMap()))
        }
    }

    @Test fun modificationDuJour() {
        val j = Jour(Who.THOMAS, d("2026-11-21"), Etat.TRAVAIL, heureSup = true, remplacement = "ordo")
        val v = jourVu(thomas, j, j.date)
        assertEquals(Etat.TRAVAIL, v.etat)
        assertTrue(v.heureSup)
        assertEquals("ordo", v.remplacement)
        assertEquals(Etat.REPOS, jourVu(thomas, null, d("2026-11-21")).etat)
    }

    @Test fun congesSurPeriode() {
        val l = poserPeriode(thomas, emptyMap(), Who.THOMAS, d("2026-12-21"), d("2026-12-27"), Etat.CONGE, 1)
        // semaine du 21/12 = 5 semaines après le 16/11 → indice 1 → vendredi
        assertEquals(listOf(21, 22, 23, 24, 26), l.map { it.date.dayOfMonth })
        val c = compter(l, Who.THOMAS, 2026)
        assertEquals(5, c.conges)
        val efface = poserPeriode(thomas, l.associateBy { it.id }, Who.THOMAS, d("2026-12-21"), d("2026-12-27"), null, 2)
        assertEquals(5, efface.size)
    }

    @Test fun enfantsUneSemaineSurDeux() {
        val e = Enfants()
        assertTrue(e.presents(d("2026-11-16")) && e.presents(d("2026-11-22")))
        assertTrue(!e.presents(d("2026-11-23")) && !e.presents(d("2026-11-29")))
        assertTrue(e.presents(d("2026-11-30")) && e.presents(d("2026-11-09").minusWeeks(1)))
        assertTrue(!e.presents(d("2026-11-09")))
        val inv = e.avec(d("2026-11-18"), false)
        assertTrue(!inv.presents(d("2026-11-18")) && inv.presents(d("2026-11-25")))
        assertTrue(!Enfants(actif = false).presents(d("2026-11-16")))
        assertEquals(e, Enfants.fromMap(e.toMap()))
    }

    @Test fun selectionMultiple() {
        // Ordo sur un jour travaillé (ven 20/11) et un repos (sam 21/11)
        val l = appliquerOrdo(thomas, emptyMap(), Who.THOMAS, emptySet(), setOf(d("2026-11-20"), d("2026-11-21")), 1)
        assertEquals(2, l.size)
        assertEquals(null, l[0].etat)
        assertEquals(Etat.TRAVAIL, l[1].etat)
        assertTrue(l.all { it.remplacement == "Ordo" })
        val m = l.associateBy { it.id }
        val retrait = appliquerOrdo(thomas, m, Who.THOMAS, joursOrdo(m, Who.THOMAS), setOf(d("2026-11-21")), 2)
        assertEquals(listOf(d("2026-11-20")), retrait.map { it.date })
        assertEquals("", retrait[0].remplacement)
        // Congés
        val c = appliquerEtat(emptyMap(), Who.CINDY, Etat.CONGE, emptySet(), setOf(d("2026-12-01"), d("2026-12-02")), 1)
        val cm = c.associateBy { it.id }
        assertEquals(setOf(d("2026-12-01"), d("2026-12-02")), joursEtat(cm, Who.CINDY, Etat.CONGE))
        val c2 = appliquerEtat(cm, Who.CINDY, Etat.CONGE, joursEtat(cm, Who.CINDY, Etat.CONGE), setOf(d("2026-12-02")), 2)
        assertEquals(1, c2.size)
        assertEquals(null, c2[0].etat)
    }

    @Test fun joursFeries() {
        assertEquals(d("2026-04-05"), paques(2026))
        assertEquals(d("2027-03-28"), paques(2027))
        assertEquals(d("2025-04-20"), paques(2025))
        assertEquals("Lundi de Pâques", ferie(d("2026-04-06")))
        assertEquals("Ascension", ferie(d("2026-05-14")))
        assertEquals("Lundi de Pentecôte", ferie(d("2026-05-25")))
        assertEquals("Noël", ferie(d("2026-12-25")))
        assertEquals(null, ferie(d("2026-12-24")))
        assertEquals(11, feries(2027).size)
    }

    @Test fun echange() {
        // Thomas : repos sam 21/11, il le déplace au mar 24/11
        val l = echangerRepos(thomas, emptyMap(), Who.THOMAS, d("2026-11-21"), d("2026-11-24"), 1)!!
        val m = l.associateBy { it.id }
        assertEquals(Etat.TRAVAIL, jourVu(thomas, m[Jour.idDe(Who.THOMAS, d("2026-11-21"))], d("2026-11-21")).etat)
        assertEquals(Etat.REPOS, jourVu(thomas, m[Jour.idDe(Who.THOMAS, d("2026-11-24"))], d("2026-11-24")).etat)
        // Deux jours travaillés : rien à échanger
        assertEquals(null, echangerRepos(thomas, emptyMap(), Who.THOMAS, d("2026-11-18"), d("2026-11-19"), 1))
        // Ré-échanger revient au roulement
        val retour = echangerRepos(thomas, m, Who.THOMAS, d("2026-11-24"), d("2026-11-21"), 2)!!
        assertTrue(retour.all { it.etat == null })
    }

    @Test fun anniversaires() {
        val a = Anniversaire("1", "Léa", 3, 12, 1990)
        assertEquals(d("2027-03-12"), a.dateEn(2027))
        assertEquals(37, a.age(2027))
        assertEquals(null, a.copy(annee = 0).age(2027))
        assertEquals(d("2027-03-12"), a.prochain(d("2026-11-25")))
        assertEquals(d("2027-03-12"), a.prochain(d("2027-03-12")))
        val b = Anniversaire("2", "Bissextile", 2, 29)
        assertEquals(d("2027-02-28"), b.dateEn(2027))
        assertEquals(d("2028-02-29"), b.dateEn(2028))
        assertTrue(Anniversaire.valide(29, 2) && !Anniversaire.valide(31, 4))
        assertEquals(listOf(a), anniversairesDu(listOf(a, b), d("2026-03-12")))
        assertEquals(a, Anniversaire.fromMap("1", a.toMap()))
    }

    @Test fun evenementSurPlusieursJours() {
        val e = Evenement("v", "Vacances", d("2026-12-21"), fin = d("2026-12-27"), type = "evt", rappel = -1)
        assertTrue(e.couvre(d("2026-12-21")) && e.couvre(d("2026-12-24")) && e.couvre(d("2026-12-27")))
        assertTrue(!e.couvre(d("2026-12-20")) && !e.couvre(d("2026-12-28")))
        assertEquals(e, Evenement.fromMap("v", e.toMap()))
        val un = Evenement("u", "Fête", d("2026-12-05"), type = "evt")
        assertTrue(un.couvre(d("2026-12-05")) && !un.couvre(d("2026-12-06")))
        // Anciens rdv sans les nouveaux champs
        val ancien = mapOf<String, Any?>("titre" to "x", "date" to "2026-12-01")
        assertEquals("rdv", Evenement.fromMap("x", ancien)!!.type)
    }

    @Test fun moisEnsembleCouple() {
        val debut = d("2025-06-27")
        assertEquals(17, moisEnsemble(debut, d("2026-11-27")))
        assertEquals(12, moisEnsemble(debut, d("2026-06-27")))
        assertEquals("1 an", texteEnsemble(12))
        assertEquals("17 mois", texteEnsemble(17))
        assertEquals("2 ans", texteEnsemble(24))
        assertEquals(null, moisEnsemble(debut, d("2026-11-26")))
        assertEquals(null, moisEnsemble(debut, debut))
        assertEquals(d("2026-12-27"), prochainMoisEnsemble(debut, d("2026-11-29")))
        // Début un 31 : le 28 février compte
        assertEquals(2, moisEnsemble(d("2026-12-31"), d("2027-02-28")))
    }

    @Test fun saints() {
        assertEquals("Geneviève", saint(d("2026-01-03")))
        assertEquals("Auguste", saint(d("2028-02-29")))
        assertEquals("Nicolas", saint(d("2026-12-06")))
        assertEquals("Sylvestre", saint(d("2026-12-31")))
        var x = d("2028-01-01")
        while (x.year == 2028) { assertTrue(saint(x).isNotBlank()); x = x.plusDays(1) }
    }

    @Test fun vacancesZoneA() {
        assertEquals("Noël", vacances(d("2026-12-19")))
        assertEquals("Noël", vacances(d("2027-01-03")))
        assertEquals(null, vacances(d("2027-01-04")))
        assertEquals("Hiver", vacances(d("2027-02-20")))
        assertEquals(null, vacances(d("2026-12-18")))
    }

    @Test fun resumeDuDimanche() {
        val st = AgendaState()
        // Mardi 8/12/2026 → dimanche 13 à 19h, semaine du 14 au 20 (Thomas : repos samedi 19, dimanche 20)
        val (quand, texte) = resumeSemaine(st, Who.THOMAS, java.time.LocalDateTime.of(2026, 12, 8, 6, 0))!!
        assertEquals(java.time.LocalDateTime.of(2026, 12, 13, 19, 0), quand)
        assertTrue(texte, texte.startsWith("Repos sam., dim."))
        // Dimanche 20h : on passe au dimanche suivant
        assertEquals(d("2026-12-20"), resumeSemaine(st, Who.THOMAS, java.time.LocalDateTime.of(2026, 12, 13, 20, 0))!!.first.toLocalDate())
    }

    @Test fun journeesSupEtPeriode() {
        val j = Jour(Who.THOMAS, d("2026-12-19"), Etat.TRAVAIL, journeeSup = true)
        assertEquals(j, Jour.fromMap(j.toMap()))
        assertTrue(jourVu(thomas, j, j.date).journeeSup)
        val l = listOf(
            j,
            Jour(Who.THOMAS, d("2026-12-10"), heureSup = true),
            Jour(Who.THOMAS, d("2026-11-05"), heureSup = true),
            Jour(Who.THOMAS, d("2026-12-26"), Etat.REPOS, journeeSup = true), // repos : ne compte pas
        )
        val c = compter(l, Who.THOMAS, d("2026-12-01"), d("2026-12-31"))
        assertEquals(1, c.journeesSup)
        assertEquals(1, c.heuresSup)
        assertEquals(2, compter(l, Who.THOMAS, d("2026-11-01"), d("2026-12-31")).heuresSup)
    }

    @Test fun rappel() {
        val e = Evenement(date = d("2026-12-02"), heure = "14:30", rappel = 60)
        val attendu = d("2026-12-02").atTime(13, 30).toInstant(ZoneOffset.UTC).toEpochMilli()
        assertEquals(attendu, e.rappelA(ZoneOffset.UTC))
        assertEquals(null, e.copy(rappel = -1).rappelA(ZoneOffset.UTC))
    }
}
