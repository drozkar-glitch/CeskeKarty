package cz.mares.ceskekarty

import kotlin.math.abs

internal fun sklonujStychyMariase(pocet: Int): String {
    return when {
        pocet == 1 -> "1 štych"
        pocet in 2..4 -> "$pocet štychy"
        else -> "$pocet štychů"
    }
}

object MariasVariantyEngine {

    // =========================================================================
    // 1. LICITOVANÝ MARIÁŠ PRO 3 HRÁČE (dražba o talon a volba trumfu z 12 karet)
    // =========================================================================

    fun novaHraLicitovany(
        jmena: List<String>,
        startForhont: Int,
        balicek: MutableList<Karta>,
        variantaPravidel: VariantaPravidel
    ): StavMarias {
        val ruceMut = List(3) { ArrayList<Karta>(10) }
        val skrytyTalon = ArrayList<Karta>(2)

        if (variantaPravidel == VariantaPravidel.SVAZOVA) {
            // Dle Čl. VII odst. 3 Obecných pravidel ČSM se rozdává ve směru hraní (5-5-5-2-5-5-5)
            val h0 = startForhont
            val h1 = (startForhont + 1) % 3
            val h2 = (startForhont + 2) % 3
            repeat(5) { if (balicek.isNotEmpty()) ruceMut[h0].add(balicek.removeAt(0)) }
            repeat(5) { if (balicek.isNotEmpty()) ruceMut[h1].add(balicek.removeAt(0)) }
            repeat(5) { if (balicek.isNotEmpty()) ruceMut[h2].add(balicek.removeAt(0)) }
            repeat(2) { if (balicek.isNotEmpty()) skrytyTalon.add(balicek.removeAt(0)) }
            repeat(5) { if (balicek.isNotEmpty()) ruceMut[h0].add(balicek.removeAt(0)) }
            repeat(5) { if (balicek.isNotEmpty()) ruceMut[h1].add(balicek.removeAt(0)) }
            repeat(5) { if (balicek.isNotEmpty()) ruceMut[h2].add(balicek.removeAt(0)) }
        } else {
            repeat(10) { if (balicek.isNotEmpty()) ruceMut[0].add(balicek.removeAt(0)) }
            repeat(10) { if (balicek.isNotEmpty()) ruceMut[1].add(balicek.removeAt(0)) }
            repeat(10) { if (balicek.isNotEmpty()) ruceMut[2].add(balicek.removeAt(0)) }
            while (balicek.isNotEmpty() && skrytyTalon.size < 2) {
                skrytyTalon.add(balicek.removeAt(0))
            }
        }

        val ruce = ruceMut.map { Karta.seradRuku(it) }
        val rezimPravidelText = variantaPravidel.kratkyNazev.lowercase()

        // Dle Čl. VII odst. 3 ČSM začíná licitovat zadák proti forhontovi (prostřední hráč vstoupí až po pasu jednoho z nich)
        val zacinajiciDrazitel = if (variantaPravidel == VariantaPravidel.SVAZOVA) {
            (startForhont + 2) % 3
        } else {
            startForhont
        }

        return StavMarias(
            jmenaHracu = jmena,
            ruceHracu = ruce,
            indexForhonta = startForhont,
            naTahu = zacinajiciDrazitel,
            faze = FazeMariase.DRAZBA,
            trumf = null,
            volenoZTalonu = false,
            zavazek = ZavazekMariase.HRA,
            zbytekProForhonta = skrytyTalon,
            talon = emptyList(),
            nasobekFlekHra = 1,
            nasobekFlekSedma = 1,
            flekovalHruObrance = false,
            flekovalSedmuObrance = false,
            pocetOdpovediFlekuVKole = 0,
            aktualniStych = emptyList(),
            cisloStychu = 1,
            pocetStychuForhont = 0,
            pocetStychuObrana = 0,
            bodyKaretForhont = 0,
            bodyKaretObrana = 0,
            hlaskyForhont = 0,
            hlaskyObrana = 0,
            stavDevatehoStychuSedma = 0,
            stavPoslednihoStychuSedma = 0,
            posledniHlaska = "Licitovaný mariáš ($rezimPravidelText) — dražbu zahajuje ${jmena[zacinajiciDrazitel]}.",
            cisloTahu = 1,
            variantaPravidel = variantaPravidel,
            posledniUzavrenyStych = emptyList(),
            posledniUzavrenyVitez = -1,
            rezimMariase = RezimMariase.LICITOVANY,
            pocetHracu = 3,
            puvodniForhont = startForhont,
            nejvyssiNabidka = null,
            prozatimniVitezDrazby = -1,
            pasovaliHraci = listOf(false, false, false),
            slozenoBezHry = false,
            lizaciBalicek = emptyList(),
            otocenyTrumf = null
        )
    }

    private fun maPravoVyrovnatMam(stav: StavMarias, indexHrace: Int): Boolean {
        if (stav.variantaPravidel != VariantaPravidel.SVAZOVA) return false
        if (stav.nejvyssiNabidka == null || stav.prozatimniVitezDrazby == indexHrace) return false
        val fh = stav.puvodniForhont
        val prostredni = (fh + 1) % 3
        if (indexHrace == fh) return true
        // Odstoupil-li forhont, přebírá jeho postavení prostřední hráč (Čl. VII odst. 3 ČSM)
        return indexHrace == prostredni && stav.pasovaliHraci.getOrElse(fh) { false }
    }

    fun zjistiPovoleneNabidkyDrazby(stav: StavMarias, indexHrace: Int): List<ZavazekMariase> {
        if (stav.faze != FazeMariase.DRAZBA || stav.naTahu != indexHrace) return emptyList()
        if (stav.pasovaliHraci.getOrElse(indexHrace) { false }) return emptyList()

        val vp = stav.variantaPravidel
        val aktualniVaha = stav.nejvyssiNabidka?.vahaProPravidla(vp) ?: 0
        val minVaha = if (maPravoVyrovnatMam(stav, indexHrace)) {
            aktualniVaha.coerceAtLeast(1)
        } else {
            aktualniVaha + 1
        }

        val ruka = stav.ruceHracu.getOrNull(indexHrace) ?: return emptyList()
        val pocetSedem = ruka.count { it.hodnota == HodnotaKarty.R7 }
        val poradi = ZavazekMariase.poradiDrazbyDlePravidel(vp)

        return poradi.filter { zav ->
            // V soutěžním licitovaném mariáši ČSM začíná licitace od Sedmy (Čl. I Pravidel soutěžního lic. mariáše),
            // v Obecných pravidlech od Hry — povolíme od Hry, pokud hráč nemá sedmu, s přesným svazovým pořadím
            if (zav.vahaProPravidla(vp) < minVaha) return@filter false
            if (vp == VariantaPravidel.SVAZOVA) {
                when {
                    zav.hlasiDveSedmy -> pocetSedem >= 2
                    zav.hlasiSedmu -> pocetSedem >= 1
                    else -> true
                }
            } else {
                true
            }
        }
    }

    private fun najdiDalsihoAktivnihoVDrazbe(stav: StavMarias, aktualni: Int, pasovali: List<Boolean>): Int {
        if (stav.variantaPravidel == VariantaPravidel.SVAZOVA) {
            val fh = stav.puvodniForhont
            val prostredni = (fh + 1) % 3
            val zadak = (fh + 2) % 3
            // Dokud nepasoval ani zadák, ani forhont, licitují jen oni dva mezi sebou (Čl. VII odst. 3 ČSM)
            if (!pasovali[fh] && !pasovali[zadak]) {
                return if (aktualni == zadak) fh else zadak
            }
            // Jakmile jeden z nich odstoupí, zapojí se prostřední hráč
            for (kandidat in listOf(prostredni, fh, zadak)) {
                if (kandidat != aktualni && !pasovali[kandidat]) return kandidat
            }
        }
        for (krok in 1..3) {
            val idx = (aktualni + krok) % 3
            if (!pasovali.getOrElse(idx) { false }) return idx
        }
        return aktualni
    }

    fun provedNabidkuDrazby(
        stav: StavMarias,
        indexHrace: Int,
        nabidka: ZavazekMariase?
    ): StavMarias {
        if (stav.faze != FazeMariase.DRAZBA || stav.naTahu != indexHrace) return stav
        val jmeno = stav.jmenaHracu.getOrElse(indexHrace) { "Hráč" }

        if (nabidka == null) {
            val novePasy = stav.pasovaliHraci.mapIndexed { idx, pas ->
                if (idx == indexHrace) true else pas
            }
            val pocetPasu = novePasy.count { it }

            if (pocetPasu >= 3 && stav.nejvyssiNabidka == null) {
                return stav.copy(
                    pasovaliHraci = novePasy,
                    slozenoBezHry = true,
                    faze = FazeMariase.KONEC,
                    posledniHlaska = "$jmeno říká Dál — všichni pasovali, rozdání se skládá bez hry.",
                    cisloTahu = stav.cisloTahu + 1
                )
            }

            if (pocetPasu >= 2 && stav.nejvyssiNabidka != null && stav.prozatimniVitezDrazby in 0..2) {
                return ukonciDrazbuAPredejTalon(
                    stav = stav.copy(pasovaliHraci = novePasy),
                    vitezIdx = stav.prozatimniVitezDrazby,
                    vydrazenyZavazek = stav.nejvyssiNabidka,
                    uvodHlasky = "$jmeno říká Dál — "
                )
            }

            val dalsi = najdiDalsihoAktivnihoVDrazbe(stav, indexHrace, novePasy)
            return stav.copy(
                pasovaliHraci = novePasy,
                naTahu = dalsi,
                posledniHlaska = if (stav.nejvyssiNabidka != null) {
                    "$jmeno říká Dál. Nejvyšší nabídka: ${stav.nejvyssiNabidka.nazev} (${stav.jmenaHracu[stav.prozatimniVitezDrazby]}) — mluví ${stav.jmenaHracu[dalsi]}."
                } else {
                    "$jmeno říká Dál — vyjadřuje se ${stav.jmenaHracu[dalsi]}."
                },
                cisloTahu = stav.cisloTahu + 1
            )
        }

        val povolene = zjistiPovoleneNabidkyDrazby(stav, indexHrace)
        if (nabidka !in povolene) return stav

        val vp = stav.variantaPravidel
        val vyrovnalMam = stav.nejvyssiNabidka != null &&
            nabidka.vahaProPravidla(vp) == stav.nejvyssiNabidka.vahaProPravidla(vp)

        val pasovaliOstatniDva = stav.pasovaliHraci.filterIndexed { i, _ -> i != indexHrace }.all { it }
        val maxZavazek = ZavazekMariase.poradiDrazbyDlePravidel(vp).last()
        val jeMaximalniNabidka = nabidka == maxZavazek && (!maPravoVyrovnatMam(
            stav.copy(nejvyssiNabidka = nabidka, prozatimniVitezDrazby = indexHrace),
            najdiDalsihoAktivnihoVDrazbe(stav, indexHrace, stav.pasovaliHraci)
        ))

        if (pasovaliOstatniDva || jeMaximalniNabidka) {
            val sloveso = if (vyrovnalMam) "říká Mám (${nabidka.nazev})" else "hlásí ${nabidka.nazev}"
            return ukonciDrazbuAPredejTalon(
                stav = stav.copy(
                    nejvyssiNabidka = nabidka,
                    prozatimniVitezDrazby = indexHrace
                ),
                vitezIdx = indexHrace,
                vydrazenyZavazek = nabidka,
                uvodHlasky = "$jmeno $sloveso — "
            )
        }

        val dalsi = najdiDalsihoAktivnihoVDrazbe(stav, indexHrace, stav.pasovaliHraci)
        val akceText = if (vyrovnalMam) "říká Mám (${nabidka.nazev})" else "nabízí ${nabidka.nazev}"
        return stav.copy(
            nejvyssiNabidka = nabidka,
            prozatimniVitezDrazby = indexHrace,
            naTahu = dalsi,
            posledniHlaska = "$jmeno $akceText! Vyjadřuje se ${stav.jmenaHracu[dalsi]}.",
            cisloTahu = stav.cisloTahu + 1
        )
    }

    private fun ukonciDrazbuAPredejTalon(
        stav: StavMarias,
        vitezIdx: Int,
        vydrazenyZavazek: ZavazekMariase,
        uvodHlasky: String
    ): StavMarias {
        val vitezJmeno = stav.jmenaHracu.getOrElse(vitezIdx) { "Forhont" }
        val spojenaRuka = stav.ruceHracu[vitezIdx] + stav.zbytekProForhonta

        return if (vydrazenyZavazek.jeBezTrumfu) {
            val serazena = Karta.seradRuku(spojenaRuka, trumf = null, betlNeboDurch = true)
            val noveRuce = stav.ruceHracu.mapIndexed { idx, r -> if (idx == vitezIdx) serazena else r }
            stav.copy(
                ruceHracu = noveRuce,
                indexForhonta = vitezIdx,
                naTahu = vitezIdx,
                faze = FazeMariase.ODKLADANI_TALONU,
                trumf = null,
                volenoZTalonu = false,
                zavazek = vydrazenyZavazek,
                zbytekProForhonta = emptyList(),
                nejvyssiNabidka = vydrazenyZavazek,
                prozatimniVitezDrazby = vitezIdx,
                rukaForhontaPredTalonem = serazena,
                posledniHlaska = "${uvodHlasky}$vitezJmeno vyhrál dražbu (${vydrazenyZavazek.nazev}), bere talon a odkládá 2 karty.",
                cisloTahu = stav.cisloTahu + 1
            )
        } else {
            val serazena = Karta.seradRuku(spojenaRuka, trumf = null, betlNeboDurch = false)
            val noveRuce = stav.ruceHracu.mapIndexed { idx, r -> if (idx == vitezIdx) serazena else r }
            stav.copy(
                ruceHracu = noveRuce,
                indexForhonta = vitezIdx,
                naTahu = vitezIdx,
                faze = FazeMariase.VOLBA_TRUMFU,
                trumf = null,
                volenoZTalonu = false,
                zavazek = vydrazenyZavazek,
                zbytekProForhonta = emptyList(),
                nejvyssiNabidka = vydrazenyZavazek,
                prozatimniVitezDrazby = vitezIdx,
                rukaForhontaPredTalonem = serazena,
                posledniHlaska = "${uvodHlasky}$vitezJmeno vyhrál dražbu (${vydrazenyZavazek.nazev}), bere talon a volí trumf z 12 karet.",
                cisloTahu = stav.cisloTahu + 1
            )
        }
    }

    fun zjistiPovoleneTrumfyPoDrazbe(stav: StavMarias): Set<BarvaKarty> {
        if (stav.rezimMariase != RezimMariase.LICITOVANY || stav.nejvyssiNabidka == null) {
            return BarvaKarty.entries.toSet()
        }
        val vp = stav.variantaPravidel
        val vydrazeny = stav.nejvyssiNabidka
        if (vp == VariantaPravidel.HOSPODSKA || !vydrazeny.hlasiSedmu) {
            return BarvaKarty.entries.toSet()
        }
        val ruka = stav.ruceHracu.getOrNull(stav.indexForhonta) ?: return BarvaKarty.entries.toSet()
        val pocetSedem = ruka.count { it.hodnota == HodnotaKarty.R7 }
        val vhodne = BarvaKarty.entries.filter { barva ->
            val maTrumf7 = Karta(barva, HodnotaKarty.R7) in ruka
            if (vydrazeny.hlasiDveSedmy) maTrumf7 && pocetSedem >= 2 else maTrumf7
        }.toSet()
        return vhodne.ifEmpty { BarvaKarty.entries.toSet() }
    }

    fun muzeVolitRovnouBetl(stav: StavMarias): Boolean {
        if (stav.rezimMariase != RezimMariase.LICITOVANY) return true
        val vp = stav.variantaPravidel
        val minVaha = stav.nejvyssiNabidka?.vahaProPravidla(vp) ?: 1
        return ZavazekMariase.BETL.vahaProPravidla(vp) >= minVaha
    }

    fun muzeVolitRovnouDurch(stav: StavMarias): Boolean {
        if (stav.rezimMariase != RezimMariase.LICITOVANY) return true
        val vp = stav.variantaPravidel
        val minVaha = stav.nejvyssiNabidka?.vahaProPravidla(vp) ?: 1
        return ZavazekMariase.DURCH.vahaProPravidla(vp) >= minVaha
    }

    private fun jeRukaNaDurch(ruka: List<Karta>): Boolean {
        val pocetEs = ruka.count { it.hodnota == HodnotaKarty.ESO }
        for (barva in BarvaKarty.entries) {
            val vBarve = ruka.filter { it.barva == barva }
            val maEso = vBarve.any { it.hodnota == HodnotaKarty.ESO }
            val maKral = vBarve.any { it.hodnota == HodnotaKarty.KRAL }
            val maSvrsek = vBarve.any { it.hodnota == HodnotaKarty.SVRSEK }
            if (vBarve.size >= 6 && maEso && maKral && maSvrsek && pocetEs >= 3) {
                return true
            }
        }
        return pocetEs == 4 && ruka.count { it.hodnota == HodnotaKarty.KRAL } >= 3
    }

    private fun jeRukaNaBetl(ruka: List<Karta>): Boolean {
        val vysoke = ruka.count {
            it.hodnota == HodnotaKarty.ESO || it.hodnota == HodnotaKarty.KRAL
        }
        if (vysoke > 0) return false
        var rizikove = 0
        for (barva in BarvaKarty.entries) {
            val vBarve = ruka.filter { it.barva == barva }
            if (vBarve.isEmpty()) continue
            val ma7 = vBarve.any { it.hodnota == HodnotaKarty.R7 }
            val ma8 = vBarve.any { it.hodnota == HodnotaKarty.R8 }
            val maSvrskaNebo10 = vBarve.count {
                it.hodnota == HodnotaKarty.SVRSEK || it.hodnota == HodnotaKarty.R10
            }
            if (maSvrskaNebo10 > 0 && !(ma7 && ma8)) {
                rizikove += maSvrskaNebo10
            } else if (!ma7 && !ma8 && vBarve.size <= 2) {
                rizikove++
            }
        }
        return rizikove <= 1
    }

    private fun ohodnotStropRukyProDrazbu(
        ruka: List<Karta>,
        variantaPravidel: VariantaPravidel,
        obtiznost: ObtiznostBota = ObtiznostBota.TEZKA,
        povaha: PovahaBota = PovahaBota.ROZVAZNY_TAKTIK
    ): ZavazekMariase? {
        if (obtiznost == ObtiznostBota.LEHKA) {
            for (barva in BarvaKarty.entries) {
                val trumfy = ruka.filter { it.barva == barva }
                if (trumfy.size >= 5 && Karta(barva, HodnotaKarty.R7) in ruka) {
                    return ZavazekMariase.HRA_A_SEDMA
                }
                if (trumfy.size >= 4) {
                    return ZavazekMariase.HRA
                }
            }
            return null
        }

        if (jeRukaNaDurch(ruka)) return ZavazekMariase.DURCH
        if (jeRukaNaBetl(ruka)) return ZavazekMariase.BETL

        var nejlepsi: ZavazekMariase? = null
        val pocetSedemCelkem = ruka.count { it.hodnota == HodnotaKarty.R7 }
        val posunPovahy = when (povaha) {
            PovahaBota.ODVAZNY_STRELEC -> -3
            PovahaBota.OPATRNY_OBRANCE -> 4
            PovahaBota.ROZVAZNY_TAKTIK -> 0
        }

        for (barva in BarvaKarty.entries) {
            val trumfy = ruka.filter { it.barva == barva }
            if (trumfy.size < 4) continue

            val trumfBody = trumfy.count {
                it.hodnota == HodnotaKarty.ESO || it.hodnota == HodnotaKarty.R10
            }
            val vedlejsiEsa = ruka.count {
                it.barva != barva && it.hodnota == HodnotaKarty.ESO
            }
            val kryteVedlejsi10 = ruka.count { k ->
                k.barva != barva && k.hodnota == HodnotaKarty.R10 &&
                    ruka.any { it.barva == k.barva && it.hodnota == HodnotaKarty.ESO }
            }
            val hl40 = if (
                Karta(barva, HodnotaKarty.SVRSEK) in ruka &&
                Karta(barva, HodnotaKarty.KRAL) in ruka
            ) 40 else 0
            val pocetHl20 = BarvaKarty.entries.count { vb ->
                vb != barva && Karta(vb, HodnotaKarty.SVRSEK) in ruka && Karta(vb, HodnotaKarty.KRAL) in ruka
            }
            // Ve svazovém mariáši platí do základu Sta nejvýše jedna hláška!
            val zapocitanaHlaskaSto = if (variantaPravidel == VariantaPravidel.SVAZOVA) {
                if (hl40 > 0) 40 else if (pocetHl20 > 0) 20 else 0
            } else {
                hl40 + pocetHl20 * 20
            }
            val maTrumf7 = Karta(barva, HodnotaKarty.R7) in ruka
            val nejdelsiPomocna7 = ruka
                .filter { it.hodnota == HodnotaKarty.R7 && it.barva != barva }
                .maxOfOrNull { s7 -> ruka.count { it.barva == s7.barva } } ?: 0

            val odhadKaret = trumfy.size * 9 + trumfBody * 9 + vedlejsiEsa * 12 + kryteVedlejsi10 * 9 + 10
            val odhadProSto = odhadKaret + zapocitanaHlaskaSto
            val odhadProHru = odhadKaret + hl40 + pocetHl20 * 20

            val smiOdvaznouHospodskou7 = variantaPravidel == VariantaPravidel.HOSPODSKA &&
                obtiznost == ObtiznostBota.TEZKA &&
                povaha == PovahaBota.ODVAZNY_STRELEC &&
                trumfy.size == 4 && maTrumf7 && trumfBody == 2 && vedlejsiEsa >= 1

            val kandidat = when {
                trumfy.size >= 5 && maTrumf7 && pocetSedemCelkem >= 2 && nejdelsiPomocna7 >= 4 && zapocitanaHlaskaSto > 0 && odhadProSto >= 106 + posunPovahy ->
                    ZavazekMariase.STO_A_DVE_SEDMY
                trumfy.size >= 5 && maTrumf7 && pocetSedemCelkem >= 2 && nejdelsiPomocna7 >= 4 && odhadProHru >= 88 + posunPovahy ->
                    ZavazekMariase.HRA_A_DVE_SEDMY
                trumfy.size >= 5 && maTrumf7 && (variantaPravidel == VariantaPravidel.HOSPODSKA || zapocitanaHlaskaSto > 0) && odhadProSto >= 102 + posunPovahy ->
                    ZavazekMariase.STO_A_SEDMA
                trumfy.size >= 4 && (variantaPravidel == VariantaPravidel.HOSPODSKA || zapocitanaHlaskaSto > 0) && odhadProSto >= 98 + posunPovahy ->
                    ZavazekMariase.STO
                (trumfy.size >= 5 && maTrumf7 && odhadProHru >= 76 + posunPovahy) || smiOdvaznouHospodskou7 ->
                    ZavazekMariase.HRA_A_SEDMA
                trumfy.size >= 4 && odhadProHru >= 66 + posunPovahy ->
                    ZavazekMariase.HRA
                variantaPravidel == VariantaPravidel.HOSPODSKA && trumfy.size >= 4 && odhadProHru >= 62 + posunPovahy ->
                    ZavazekMariase.HRA
                else -> null
            }

            if (kandidat != null && (nejlepsi == null || kandidat.vahaProPravidla(variantaPravidel) > nejlepsi.vahaProPravidla(variantaPravidel))) {
                nejlepsi = kandidat
            }
        }
        return nejlepsi
    }

    fun provedTahDrazbyBota(
        stav: StavMarias,
        obtiznost: ObtiznostBota = ObtiznostBota.TEZKA
    ): StavMarias {
        val idx = stav.naTahu
        val povolene = zjistiPovoleneNabidkyDrazby(stav, idx)
        if (povolene.isEmpty()) {
            return provedNabidkuDrazby(stav, idx, null)
        }
        val vp = stav.variantaPravidel
        val ruka = stav.ruceHracu.getOrNull(idx) ?: return provedNabidkuDrazby(stav, idx, null)
        val povaha = zjistiPovahuBota(stav.jmenaHracu.getOrElse(idx) { "" })
        val strop = ohodnotStropRukyProDrazbu(ruka, vp, obtiznost, povaha)
            ?: return provedNabidkuDrazby(stav, idx, null)

        val dosazitelne = povolene.filter { it.vahaProPravidla(vp) <= strop.vahaProPravidla(vp) }
        if (dosazitelne.isEmpty()) {
            return provedNabidkuDrazby(stav, idx, null)
        }

        // Hospodský dražební blaf Mistra: s listem na Stovku/Betl/Durch projde v dražbě klidně přes falešnou Hru a sedmu,
        // kterou po vzetí talonu přehodí na svůj skutečný vyšší závazek.
        val prvniMozna = dosazitelne.first()
        if (vp == VariantaPravidel.HOSPODSKA &&
            obtiznost == ObtiznostBota.TEZKA &&
            prvniMozna == ZavazekMariase.HRA_A_SEDMA &&
            strop in setOf(ZavazekMariase.STO, ZavazekMariase.BETL, ZavazekMariase.DURCH) &&
            povaha == PovahaBota.OPATRNY_OBRANCE &&
            strop in dosazitelne
        ) {
            return provedNabidkuDrazby(stav, idx, strop)
        }

        return provedNabidkuDrazby(stav, idx, prvniMozna)
    }

    fun zvolTrumfPoDrazbeBot(stav: StavMarias): StavMarias {
        val idx = stav.indexForhonta
        val ruka12 = stav.ruceHracu.getOrNull(idx) ?: return stav
        val vp = stav.variantaPravidel
        val vydrazeno = stav.nejvyssiNabidka ?: ZavazekMariase.HRA

        if (muzeVolitRovnouDurch(stav) && !vydrazeno.hlasiDveSedmy && jeRukaNaDurch(ruka12.take(10))) {
            return MariasEngine.zvolTrumfNeboHruBezTrumfu(stav, null, false, ZavazekMariase.DURCH)
        }
        if (muzeVolitRovnouBetl(stav) &&
            vydrazeno.vahaProPravidla(vp) <= ZavazekMariase.BETL.vahaProPravidla(vp) &&
            jeRukaNaBetl(ruka12.drop(2))
        ) {
            return MariasEngine.zvolTrumfNeboHruBezTrumfu(stav, null, false, ZavazekMariase.BETL)
        }

        val povoleneBarvy = zjistiPovoleneTrumfyPoDrazbe(stav)
        // Pokud hráč vydražil v hospodském režimu Hru a sedmu jako dražební blaf bez trumfové 7 v ruce,
        // po talonu přejde na Stovku, pokud ji unese.
        val nejlepsiBarva = povoleneBarvy.maxByOrNull { b ->
            val vBarve = ruka12.filter { it.barva == b }
            val hl40 = if (
                Karta(b, HodnotaKarty.SVRSEK) in ruka12 &&
                Karta(b, HodnotaKarty.KRAL) in ruka12
            ) 25 else 0
            val ma7 = if (Karta(b, HodnotaKarty.R7) in ruka12) 10 else 0
            val cerveneBonus = if (b == BarvaKarty.CERVENE) 6 else 0
            vBarve.size * 14 + vBarve.sumOf { it.hodnota.silaMarias } + hl40 + ma7 + cerveneBonus
        } ?: povoleneBarvy.first()

        val cilovyZavazek = if (vp == VariantaPravidel.HOSPODSKA &&
            vydrazeno == ZavazekMariase.HRA_A_SEDMA &&
            Karta(nejlepsiBarva, HodnotaKarty.R7) !in ruka12
        ) {
            ZavazekMariase.STO
        } else {
            vydrazeno
        }

        return MariasEngine.zvolTrumfNeboHruBezTrumfu(stav, nejlepsiBarva, false, cilovyZavazek)
    }

    fun vyhodnotSlozenouDrazbu(stav: StavMarias): VyuctovaniMariase {
        val polozky = listOf(
            PolozkaVyuctovaniMariase(
                popis = "Průběh dražby",
                hodnotaText = "Všichni 3 hráči dali Dál",
                jeZvyraznena = true
            ),
            PolozkaVyuctovaniMariase(
                popis = "Vyúčtování rozdání",
                hodnotaText = "0 tereziánů (smír bez hry)",
                jeZvyraznena = false
            )
        )
        val hraci = stav.jmenaHracu.take(3).mapIndexed { idx, jm ->
            HracVyuctovaniMariase(
                indexHrace = idx,
                jmenoHrace = jm,
                jeVitez = false,
                bodyZapasu = 0,
                zmenaTerezianu = 0
            )
        }
        return VyuctovaniMariase(
            nadpis = "Složeno bez hry",
            podnadpis = "Licitovaný mariáš • ${stav.variantaPravidel.kratkyNazev} pravidla",
            polozky = polozky,
            hraci = hraci
        )
    }

    // =========================================================================
    // 2. LÍZACÍ MARIÁŠ PRO 2 HRÁČE (5 karet, otočený trumf, volné lízání -> přísnost)
    // =========================================================================

    fun novaHraLizaci(
        jmena: List<String>,
        startForhont: Int,
        balicek: MutableList<Karta>,
        variantaPravidel: VariantaPravidel
    ): StavMarias {
        val ruka0 = ArrayList<Karta>(5)
        val ruka1 = ArrayList<Karta>(5)
        repeat(5) { if (balicek.isNotEmpty()) ruka0.add(balicek.removeAt(0)) }
        repeat(5) { if (balicek.isNotEmpty()) ruka1.add(balicek.removeAt(0)) }

        val lizaci = balicek.toList()
        val otoceny = lizaci.lastOrNull()
        val trumfBarva = otoceny?.barva ?: BarvaKarty.CERVENE
        val vynasejici = startForhont.mod(2)

        val ruce = listOf(
            Karta.seradRuku(ruka0, trumf = trumfBarva, betlNeboDurch = false),
            Karta.seradRuku(ruka1, trumf = trumfBarva, betlNeboDurch = false)
        )
        val popisOtocene = otoceny?.celyNazev() ?: trumfBarva.ceskyNazev

        return StavMarias(
            jmenaHracu = jmena.take(2),
            ruceHracu = ruce,
            indexForhonta = vynasejici,
            naTahu = vynasejici,
            faze = FazeMariase.SEHRAVKA,
            trumf = trumfBarva,
            volenoZTalonu = false,
            zavazek = ZavazekMariase.HRA,
            zbytekProForhonta = emptyList(),
            talon = emptyList(),
            nasobekFlekHra = 1,
            nasobekFlekSedma = 1,
            flekovalHruObrance = false,
            flekovalSedmuObrance = false,
            pocetOdpovediFlekuVKole = 0,
            aktualniStych = emptyList(),
            cisloStychu = 1,
            pocetStychuForhont = 0,
            pocetStychuObrana = 0,
            bodyKaretForhont = 0,
            bodyKaretObrana = 0,
            hlaskyForhont = 0,
            hlaskyObrana = 0,
            stavDevatehoStychuSedma = 0,
            stavPoslednihoStychuSedma = 0,
            posledniHlaska = "Lízací mariáš! Otočený trumf: $popisOtocene — vynáší ${jmena[vynasejici]}.",
            cisloTahu = 1,
            variantaPravidel = variantaPravidel,
            posledniUzavrenyStych = emptyList(),
            posledniUzavrenyVitez = -1,
            rezimMariase = RezimMariase.LIZACI,
            pocetHracu = 2,
            puvodniForhont = vynasejici,
            nejvyssiNabidka = null,
            prozatimniVitezDrazby = -1,
            pasovaliHraci = listOf(false, false),
            slozenoBezHry = false,
            lizaciBalicek = lizaci,
            otocenyTrumf = otoceny
        )
    }

    fun muzeVymenitTrumfovouSedmu(stav: StavMarias, indexHrace: Int): Boolean {
        if (stav.rezimMariase != RezimMariase.LIZACI || stav.faze != FazeMariase.SEHRAVKA) return false
        if (stav.naTahu != indexHrace || stav.aktualniStych.isEmpty().not()) return false
        val minVelikostTalonu = if (stav.variantaPravidel == VariantaPravidel.SVAZOVA) 4 else 2
        if (stav.lizaciBalicek.size < minVelikostTalonu) return false
        val otoceny = stav.otocenyTrumf ?: return false
        if (otoceny.hodnota == HodnotaKarty.R7) return false
        val trumfBarva = stav.trumf ?: return false
        val ruka = stav.ruceHracu.getOrNull(indexHrace) ?: return false
        return Karta(trumfBarva, HodnotaKarty.R7) in ruka
    }

    fun vymenTrumfovouSedmu(stav: StavMarias, indexHrace: Int): StavMarias {
        if (!muzeVymenitTrumfovouSedmu(stav, indexHrace)) return stav
        val trumfBarva = stav.trumf ?: return stav
        val otoceny = stav.otocenyTrumf ?: return stav
        val trumfSedma = Karta(trumfBarva, HodnotaKarty.R7)

        val upravenaRuka = Karta.seradRuku(
            stav.ruceHracu[indexHrace].filterNot { it == trumfSedma } + otoceny,
            trumf = trumfBarva,
            betlNeboDurch = false
        )
        val noveRuce = stav.ruceHracu.mapIndexed { idx, r ->
            if (idx == indexHrace) upravenaRuka else r
        }
        val novyLizaci = stav.lizaciBalicek.dropLast(1) + trumfSedma
        val jmeno = stav.jmenaHracu.getOrElse(indexHrace) { "Hráč" }

        return stav.copy(
            ruceHracu = noveRuce,
            lizaciBalicek = novyLizaci,
            otocenyTrumf = trumfSedma,
            posledniUzavrenyStych = emptyList(),
            posledniUzavrenyVitez = -1,
            posledniHlaska = "$jmeno mění trumfovou sedmu za ${otoceny.celyNazev()}!",
            cisloTahu = stav.cisloTahu + 1
        )
    }

    fun zjistiPovoleneKartyLizaci(stav: StavMarias, indexHrace: Int): Set<Karta> {
        if (stav.faze != FazeMariase.SEHRAVKA || stav.naTahu != indexHrace) return emptySet()
        val ruka = stav.ruceHracu.getOrNull(indexHrace) ?: return emptySet()
        if (ruka.isEmpty()) return emptySet()

        if (stav.lizaciBalicek.isNotEmpty() || stav.aktualniStych.isEmpty()) {
            return ruka.toSet()
        }

        val vynesena = stav.aktualniStych.first().karta
        val vBarve = ruka.filter { it.barva == vynesena.barva }
        if (vBarve.isNotEmpty()) {
            val vyssi = vBarve.filter { it.hodnota.silaMarias > vynesena.hodnota.silaMarias }
            return (if (vyssi.isNotEmpty()) vyssi else vBarve).toSet()
        }

        val trumf = stav.trumf
        if (trumf != null) {
            val trumfyVRuce = ruka.filter { it.barva == trumf }
            if (trumfyVRuce.isNotEmpty()) {
                return trumfyVRuce.toSet()
            }
        }

        return ruka.toSet()
    }

    private fun urciVitezeDvojStychu(
        prvni: TahStychuMariase,
        druhy: TahStychuMariase,
        trumf: BarvaKarty?
    ): Int {
        return when {
            druhy.karta.barva == prvni.karta.barva -> {
                if (druhy.karta.hodnota.silaMarias > prvni.karta.hodnota.silaMarias) {
                    druhy.indexHrace
                } else {
                    prvni.indexHrace
                }
            }
            trumf != null && druhy.karta.barva == trumf && prvni.karta.barva != trumf ->
                druhy.indexHrace
            else ->
                prvni.indexHrace
        }
    }

    fun zahrajKartuLizaci(stav: StavMarias, indexHrace: Int, karta: Karta): StavMarias {
        val povolene = zjistiPovoleneKartyLizaci(stav, indexHrace)
        if (karta !in povolene) return stav

        val jmeno = stav.jmenaHracu.getOrElse(indexHrace) { "Hráč" }
        val zbylaRuka = Karta.seradRuku(
            stav.ruceHracu[indexHrace].filterNot { it == karta },
            trumf = stav.trumf,
            betlNeboDurch = false
        )
        val rucePoOdehrani = stav.ruceHracu.mapIndexed { idx, r ->
            if (idx == indexHrace) zbylaRuka else r
        }

        var noveHlaskyForhont = stav.hlaskyForhont
        var noveHlaskyObrana = stav.hlaskyObrana
        var hlaskaZprava = ""

        if (karta.hodnota == HodnotaKarty.SVRSEK || karta.hodnota == HodnotaKarty.KRAL) {
            val hledana = if (karta.hodnota == HodnotaKarty.SVRSEK) HodnotaKarty.KRAL else HodnotaKarty.SVRSEK
            if (zbylaRuka.any { it.barva == karta.barva && it.hodnota == hledana }) {
                val bodyHlasky = if (karta.barva == stav.trumf) 40 else 20
                if (indexHrace == stav.indexForhonta) {
                    noveHlaskyForhont += bodyHlasky
                } else {
                    noveHlaskyObrana += bodyHlasky
                }
                hlaskaZprava = " (+hláška $bodyHlasky!)"
            }
        }

        val novyStych = stav.aktualniStych + TahStychuMariase(indexHrace, jmeno, karta)

        if (novyStych.size == 1) {
            val druhyHrac = 1 - indexHrace
            return stav.copy(
                ruceHracu = rucePoOdehrani,
                aktualniStych = novyStych,
                naTahu = druhyHrac,
                hlaskyForhont = noveHlaskyForhont,
                hlaskyObrana = noveHlaskyObrana,
                posledniUzavrenyStych = emptyList(),
                posledniUzavrenyVitez = -1,
                posledniHlaska = "$jmeno vynáší ${karta.celyNazev()}$hlaskaZprava.",
                cisloTahu = stav.cisloTahu + 1
            )
        }

        val vitez = urciVitezeDvojStychu(novyStych[0], novyStych[1], stav.trumf)
        val porazeny = 1 - vitez
        val bodyStychu = novyStych.sumOf { it.karta.hodnota.bodyMariasSedma }

        val ruceMut = rucePoOdehrani.map { it.toMutableList() }
        var novyLizaci = stav.lizaciBalicek
        var novyOtoceny = stav.otocenyTrumf
        val bylTalonPredDobranim = novyLizaci.isNotEmpty()

        if (novyLizaci.size >= 2) {
            ruceMut[vitez].add(novyLizaci[0])
            ruceMut[porazeny].add(novyLizaci[1])
            novyLizaci = novyLizaci.drop(2)
            novyOtoceny = novyLizaci.lastOrNull()
        }

        val serazeneRuce = ruceMut.map {
            Karta.seradRuku(it, trumf = stav.trumf, betlNeboDurch = false)
        }
        val jePosledniStych = novyLizaci.isEmpty() && serazeneRuce.all { it.isEmpty() }
        val bonusPosledni = if (jePosledniStych) 10 else 0

        val pripisForhont = vitez == stav.indexForhonta
        val noveBodyForhont = stav.bodyKaretForhont + if (pripisForhont) bodyStychu + bonusPosledni else 0
        val noveBodyObrana = stav.bodyKaretObrana + if (!pripisForhont) bodyStychu + bonusPosledni else 0
        val noveStychyForhont = stav.pocetStychuForhont + if (pripisForhont) 1 else 0
        val noveStychyObrana = stav.pocetStychuObrana + if (!pripisForhont) 1 else 0

        var novyStavPosledniSedmy = stav.stavPoslednihoStychuSedma
        if (jePosledniStych && stav.trumf != null) {
            val trumfSedma = Karta(stav.trumf, HodnotaKarty.R7)
            val tahSedmy = novyStych.firstOrNull { it.karta == trumfSedma }
            if (tahSedmy != null) {
                novyStavPosledniSedmy = if (tahSedmy.indexHrace == vitez) {
                    if (vitez == stav.indexForhonta) 1 else 2
                } else {
                    if (tahSedmy.indexHrace == stav.indexForhonta) -1 else -2
                }
            }
        }

        val jmenoViteze = stav.jmenaHracu.getOrElse(vitez) { "Hráč" }
        val zaverecnaHlaska = when {
            jePosledniStych ->
                "$jmenoViteze bere poslední 16. štych (+10 b.)$hlaskaZprava! Konec rozdání."
            bylTalonPredDobranim && novyLizaci.isEmpty() ->
                "$jmenoViteze bere štych (${bodyStychu} b.)$hlaskaZprava — talon je dobraný, nyní se přiznává barva a trumfuje!"
            else ->
                "$jmenoViteze bere štych (${bodyStychu} b.)$hlaskaZprava a vynáší."
        }

        return stav.copy(
            ruceHracu = serazeneRuce,
            aktualniStych = emptyList(),
            naTahu = vitez,
            cisloStychu = if (jePosledniStych) stav.cisloStychu else stav.cisloStychu + 1,
            pocetStychuForhont = noveStychyForhont,
            pocetStychuObrana = noveStychyObrana,
            bodyKaretForhont = noveBodyForhont,
            bodyKaretObrana = noveBodyObrana,
            hlaskyForhont = noveHlaskyForhont,
            hlaskyObrana = noveHlaskyObrana,
            stavPoslednihoStychuSedma = novyStavPosledniSedmy,
            lizaciBalicek = novyLizaci,
            otocenyTrumf = novyOtoceny,
            faze = if (jePosledniStych) FazeMariase.KONEC else FazeMariase.SEHRAVKA,
            posledniUzavrenyStych = novyStych,
            posledniUzavrenyVitez = vitez,
            posledniHlaska = zaverecnaHlaska,
            cisloTahu = stav.cisloTahu + 1
        )
    }

    fun vyhodnotLizaciMariase(stav: StavMarias): VyuctovaniMariase {
        val idxA = stav.indexForhonta
        val idxB = 1 - idxA
        val jmenoA = stav.jmenaHracu.getOrElse(idxA) { "Hráč 1" }
        val jmenoB = stav.jmenaHracu.getOrElse(idxB) { "Hráč 2" }
        val jeSvazova = stav.variantaPravidel == VariantaPravidel.SVAZOVA

        val platneHlaskyA = if (jeSvazova || stav.pocetStychuForhont > 0) stav.hlaskyForhont else 0
        val platneHlaskyB = if (jeSvazova || stav.pocetStychuObrana > 0) stav.hlaskyObrana else 0
        val celkemA = stav.bodyKaretForhont + platneHlaskyA
        val celkemB = stav.bodyKaretObrana + platneHlaskyB

        val cerveneNasobek = if (stav.trumf == BarvaKarty.CERVENE) 2 else 1
        val polozky = ArrayList<PolozkaVyuctovaniMariase>()

        val bodyHrace0 = if (idxA == 0) celkemA else celkemB
        val kartyHrace0 = if (idxA == 0) stav.bodyKaretForhont else stav.bodyKaretObrana
        val hlaskyHrace0 = if (idxA == 0) platneHlaskyA else platneHlaskyB
        val stychyHrace0 = if (idxA == 0) stav.pocetStychuForhont else stav.pocetStychuObrana

        val bodyHrace1 = if (idxA == 1) celkemA else celkemB
        val kartyHrace1 = if (idxA == 1) stav.bodyKaretForhont else stav.bodyKaretObrana
        val hlaskyHrace1 = if (idxA == 1) platneHlaskyA else platneHlaskyB
        val stychyHrace1 = if (idxA == 1) stav.pocetStychuForhont else stav.pocetStychuObrana

        polozky.add(
            PolozkaVyuctovaniMariase(
                popis = stav.jmenaHracu.getOrElse(0) { "Hráč 1" },
                hodnotaText = "$bodyHrace0 b. (${kartyHrace0}+hl. $hlaskyHrace0 • ${sklonujStychyMariase(stychyHrace0)})",
                jeZvyraznena = bodyHrace0 > bodyHrace1
            )
        )
        polozky.add(
            PolozkaVyuctovaniMariase(
                popis = stav.jmenaHracu.getOrElse(1) { "Hráč 2" },
                hodnotaText = "$bodyHrace1 b. (${kartyHrace1}+hl. $hlaskyHrace1 • ${sklonujStychyMariase(stychyHrace1)})",
                jeZvyraznena = bodyHrace1 > bodyHrace0
            )
        )

        val trumfNazev = stav.trumf?.ceskyNazev ?: "—"
        polozky.add(
            PolozkaVyuctovaniMariase(
                popis = "Trumfová barva",
                hodnotaText = if (cerveneNasobek == 2) "$trumfNazev (2× sazba)" else trumfNazev,
                jeZvyraznena = cerveneNasobek == 2
            )
        )

        val vitezBodu = if (celkemA > celkemB) idxA else idxB
        val bodyViteze = maxOf(celkemA, celkemB)
        val stychyPorazeneho = if (vitezBodu == idxA) stav.pocetStychuObrana else stav.pocetStychuForhont
        val smerProA = if (vitezBodu == idxA) 1 else -1

        var jednotkyProA = 0
        if (bodyViteze >= 100) {
            val desitkyNadSto = (bodyViteze - 100) / 10
            val sazbaStovky = if (jeSvazova) {
                2 * (1 + desitkyNadSto) * cerveneNasobek
            } else {
                (2 + desitkyNadSto) * cerveneNasobek
            }
            jednotkyProA += smerProA * sazbaStovky
            val jmenoVit = stav.jmenaHracu.getOrElse(vitezBodu) { "Vítěz" }
            polozky.add(
                PolozkaVyuctovaniMariase(
                    popis = "Tichá stovka ($jmenoVit: $bodyViteze b.)",
                    hodnotaText = "${sazbaStovky * 10} b.",
                    jeZvyraznena = true
                )
            )
        } else {
            val sazbaHry = 1 * cerveneNasobek
            jednotkyProA += smerProA * sazbaHry
            polozky.add(
                PolozkaVyuctovaniMariase(
                    popis = "Výhra na body",
                    hodnotaText = "${sazbaHry * 10} b.",
                    jeZvyraznena = false
                )
            )
        }

        if (!jeSvazova && stychyPorazeneho == 0) {
            val sazbaKanar = 2 * cerveneNasobek
            jednotkyProA += smerProA * sazbaKanar
            polozky.add(
                PolozkaVyuctovaniMariase(
                    popis = "Kanár (soupeř bez štychu)",
                    hodnotaText = "+${sazbaKanar * 10} b.",
                    jeZvyraznena = true
                )
            )
        }

        val sazbaTicha7 = (if (jeSvazova) 1 else 2) * cerveneNasobek
        val sazbaZabita7 = (if (jeSvazova) 1 else 4) * cerveneNasobek
        when (stav.stavPoslednihoStychuSedma) {
            1 -> {
                jednotkyProA += sazbaTicha7
                polozky.add(
                    PolozkaVyuctovaniMariase(
                        popis = "Tichá sedma v 16. štychu ($jmenoA)",
                        hodnotaText = "+${sazbaTicha7 * 10} b.",
                        jeZvyraznena = true
                    )
                )
            }
            -1 -> {
                jednotkyProA -= sazbaZabita7
                polozky.add(
                    PolozkaVyuctovaniMariase(
                        popis = "Zabitá tichá sedma ($jmenoB zabil tichou sedmu)",
                        hodnotaText = "${sazbaZabita7 * 10} b.",
                        jeZvyraznena = true
                    )
                )
            }
            2 -> {
                jednotkyProA -= sazbaTicha7
                polozky.add(
                    PolozkaVyuctovaniMariase(
                        popis = "Tichá sedma v 16. štychu ($jmenoB)",
                        hodnotaText = "+${sazbaTicha7 * 10} b.",
                        jeZvyraznena = true
                    )
                )
            }
            -2 -> {
                jednotkyProA += sazbaZabita7
                polozky.add(
                    PolozkaVyuctovaniMariase(
                        popis = "Zabitá tichá sedma ($jmenoA zabil tichou sedmu)",
                        hodnotaText = "${sazbaZabita7 * 10} b.",
                        jeZvyraznena = true
                    )
                )
            }
        }

        val ziskA = jednotkyProA * 10
        val zisk0 = if (idxA == 0) ziskA else -ziskA
        val zisk1 = -zisk0

        val nadpis = when {
            zisk0 > 0 -> "Vítězí ${stav.jmenaHracu.getOrElse(0) { "Hráč 1" }}!"
            zisk1 > 0 -> "Vítězí ${stav.jmenaHracu.getOrElse(1) { "Hráč 2" }}!"
            else -> "Smír u stolu!"
        }

        val hraci = listOf(
            HracVyuctovaniMariase(
                indexHrace = 0,
                jmenoHrace = stav.jmenaHracu.getOrElse(0) { "Hráč 1" },
                jeVitez = if (zisk0 != 0) zisk0 > 0 else vitezBodu == 0,
                bodyZapasu = zisk0,
                zmenaTerezianu = zisk0
            ),
            HracVyuctovaniMariase(
                indexHrace = 1,
                jmenoHrace = stav.jmenaHracu.getOrElse(1) { "Hráč 2" },
                jeVitez = if (zisk1 != 0) zisk1 > 0 else vitezBodu == 1,
                bodyZapasu = zisk1,
                zmenaTerezianu = zisk1
            )
        )

        val celkovaSazba = abs(zisk0)
        polozky.add(
            PolozkaVyuctovaniMariase(
                popis = "Celková bilance hry",
                hodnotaText = "$celkovaSazba tereziánů",
                jeZvyraznena = true
            )
        )

        return VyuctovaniMariase(
            nadpis = nadpis,
            podnadpis = "Lízací mariáš • ${stav.variantaPravidel.kratkyNazev} pravidla",
            polozky = polozky,
            hraci = hraci
        )
    }
}
