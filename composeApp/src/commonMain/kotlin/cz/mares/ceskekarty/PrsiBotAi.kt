package cz.mares.ceskekarty

import kotlin.random.Random

private sealed class AkceBotaPrsi {
    data object LiznoutNeboStat : AkceBotaPrsi()
    data class ZvolitBarvu(val barva: BarvaKarty) : AkceBotaPrsi()
    data class ZahratKartu(val karta: Karta, val barvaSvrskem: BarvaKarty? = null) : AkceBotaPrsi()
}

private class CitacUzluPrsi(var zbyva: Int)

private class SimStavPrsi(
    val pocetHracu: Int,
    val variantaPravidel: VariantaPravidel,
    val ruce: List<List<Karta>>,
    val lizaci: List<Karta>,
    val lizaciIdx: Int,
    val vrchniKarta: Karta,
    val zvolenaBarvaSvrskem: BarvaKarty?,
    val aktivniSedmyPocet: Int,
    val aktivniEsoStoji: Boolean,
    val naTahu: Int,
    val poradiDohrani: List<Int>,
    val ziviHraci: List<Boolean>,
    val posledniPraveDohrany: Int,
    val jeKonec: Boolean
) {
    val platnaBarva: BarvaKarty
        get() = zvolenaBarvaSvrskem ?: vrchniKarta.barva
}

internal object PrsiBotAi {

    private val CERVENA_SEDMA = Karta(BarvaKarty.CERVENE, HodnotaKarty.R7)

    private val VSECHNY_KARTY_32: List<Karta> = buildList(32) {
        for (b in BarvaKarty.entries) {
            for (h in HodnotaKarty.entries) {
                add(Karta(b, h))
            }
        }
    }

    private fun dalsiAktivniSim(sim: SimStavPrsi, odIndexu: Int, noveRuce: List<List<Karta>>, novePoradi: List<Int>): Int {
        return PrsiEngine.najdiDalsihoAktivnihoHrace(odIndexu, sim.pocetHracu, noveRuce, novePoradi)
    }

    private fun povoleneKartySim(sim: SimStavPrsi, hrac: Int): List<Karta> {
        val ruka = sim.ruce[hrac]
        if (ruka.isEmpty() || hrac in sim.poradiDohrani) return emptyList()
        if (sim.variantaPravidel == VariantaPravidel.HOSPODSKA &&
            sim.posledniPraveDohrany in 0 until sim.pocetHracu &&
            sim.posledniPraveDohrany in sim.poradiDohrani &&
            !PrsiEngine.maPokracovatDohravani(
                variantaPravidel = sim.variantaPravidel,
                pocetHracu = sim.pocetHracu,
                ruce = sim.ruce,
                poradiDohrani = sim.poradiDohrani,
                ziviHraci = sim.ziviHraci
            )
        ) {
            if (CERVENA_SEDMA !in ruka) return emptyList()
            val pasuje = sim.aktivniSedmyPocet > 0 ||
                (!sim.aktivniEsoStoji && (
                    sim.platnaBarva == BarvaKarty.CERVENE ||
                        sim.vrchniKarta.hodnota == HodnotaKarty.R7
                    ))
            return if (pasuje) listOf(CERVENA_SEDMA) else emptyList()
        }
        if (sim.aktivniSedmyPocet > 0) {
            return ruka.filter { it.hodnota == HodnotaKarty.R7 }
        }
        if (sim.aktivniEsoStoji) {
            return ruka.filter { it.hodnota == HodnotaKarty.ESO }
        }
        val barva = sim.platnaBarva
        val hod = sim.vrchniKarta.hodnota
        return ruka.filter { k ->
            k.hodnota == HodnotaKarty.SVRSEK || k.barva == barva || k.hodnota == hod
        }
    }

    private fun simLizniNeboStuj(sim: SimStavPrsi): SimStavPrsi {
        val hrac = sim.naTahu
        val dalsi = dalsiAktivniSim(sim, hrac, sim.ruce, sim.poradiDohrani)
        if (sim.aktivniEsoStoji) {
            return SimStavPrsi(
                pocetHracu = sim.pocetHracu,
                variantaPravidel = sim.variantaPravidel,
                ruce = sim.ruce,
                lizaci = sim.lizaci,
                lizaciIdx = sim.lizaciIdx,
                vrchniKarta = sim.vrchniKarta,
                zvolenaBarvaSvrskem = sim.zvolenaBarvaSvrskem,
                aktivniSedmyPocet = 0,
                aktivniEsoStoji = false,
                naTahu = dalsi,
                poradiDohrani = sim.poradiDohrani,
                ziviHraci = sim.ziviHraci,
                posledniPraveDohrany = -1,
                jeKonec = false
            )
        }

        val kolik = if (sim.aktivniSedmyPocet > 0) sim.aktivniSedmyPocet * 2 else 1
        var lIdx = sim.lizaciIdx
        val novaRuka = ArrayList<Karta>(sim.ruce[hrac].size + kolik)
        novaRuka.addAll(sim.ruce[hrac])
        repeat(kolik) {
            if (lIdx < sim.lizaci.size) {
                novaRuka.add(sim.lizaci[lIdx++])
            }
        }
        val noveRuce = sim.ruce.mapIndexed { i, r -> if (i == hrac) novaRuka else r }
        if (sim.ruce[hrac].isEmpty() && novaRuka.isEmpty()) {
            val novePoradi = sim.poradiDohrani + hrac
            return SimStavPrsi(
                pocetHracu = sim.pocetHracu,
                variantaPravidel = sim.variantaPravidel,
                ruce = noveRuce,
                lizaci = sim.lizaci,
                lizaciIdx = lIdx,
                vrchniKarta = sim.vrchniKarta,
                zvolenaBarvaSvrskem = sim.zvolenaBarvaSvrskem,
                aktivniSedmyPocet = 0,
                aktivniEsoStoji = false,
                naTahu = dalsi,
                poradiDohrani = novePoradi,
                ziviHraci = sim.ziviHraci,
                posledniPraveDohrany = -1,
                jeKonec = true
            )
        }
        val konecPoLiznuti = sim.poradiDohrani.isNotEmpty() &&
            !PrsiEngine.maPokracovatDohravani(
                variantaPravidel = sim.variantaPravidel,
                pocetHracu = sim.pocetHracu,
                ruce = noveRuce,
                poradiDohrani = sim.poradiDohrani,
                ziviHraci = sim.ziviHraci
            )
        return SimStavPrsi(
            pocetHracu = sim.pocetHracu,
            variantaPravidel = sim.variantaPravidel,
            ruce = noveRuce,
            lizaci = sim.lizaci,
            lizaciIdx = lIdx,
            vrchniKarta = sim.vrchniKarta,
            zvolenaBarvaSvrskem = sim.zvolenaBarvaSvrskem,
            aktivniSedmyPocet = 0,
            aktivniEsoStoji = false,
            naTahu = dalsi,
            poradiDohrani = sim.poradiDohrani,
            ziviHraci = sim.ziviHraci,
            posledniPraveDohrany = -1,
            jeKonec = konecPoLiznuti
        )
    }

    private fun simZahrajKartu(sim: SimStavPrsi, karta: Karta, barvaSvrskem: BarvaKarty?): SimStavPrsi {
        val hrac = sim.naTahu
        val puvRuka = sim.ruce[hrac]
        val novaRuka = ArrayList<Karta>(puvRuka.size - 1)
        var odebrano = false
        for (k in puvRuka) {
            if (!odebrano && k == karta) {
                odebrano = true
            } else {
                novaRuka.add(k)
            }
        }
        val noveRuce = sim.ruce.mapIndexed { i, r -> if (i == hrac) novaRuka else r }
        val novaZvolenaBarva = if (karta.hodnota == HodnotaKarty.SVRSEK) (barvaSvrskem ?: karta.barva) else null

        if (sim.variantaPravidel == VariantaPravidel.HOSPODSKA &&
            sim.aktivniEsoStoji &&
            karta.hodnota == HodnotaKarty.ESO
        ) {
            val cekajiciVitez = (0 until sim.pocetHracu).firstOrNull {
                it != hrac && it !in sim.poradiDohrani && sim.ruce[it].isEmpty()
            }
            if (cekajiciVitez != null) {
                val novePoradi = sim.poradiDohrani + cekajiciVitez
                return SimStavPrsi(
                    pocetHracu = sim.pocetHracu,
                    variantaPravidel = sim.variantaPravidel,
                    ruce = noveRuce,
                    lizaci = sim.lizaci,
                    lizaciIdx = sim.lizaciIdx,
                    vrchniKarta = karta,
                    zvolenaBarvaSvrskem = null,
                    aktivniSedmyPocet = 0,
                    aktivniEsoStoji = false,
                    naTahu = cekajiciVitez,
                    poradiDohrani = novePoradi,
                    ziviHraci = sim.ziviHraci,
                    posledniPraveDohrany = -1,
                    jeKonec = true
                )
            }
        }

        val vracenyIdx = sim.posledniPraveDohrany
        if (sim.variantaPravidel == VariantaPravidel.HOSPODSKA &&
            vracenyIdx in 0 until sim.pocetHracu &&
            vracenyIdx in sim.poradiDohrani
        ) {
            if (karta == CERVENA_SEDMA) {
                val celkemSedem = sim.aktivniSedmyPocet + 1
                val kolikBere = (celkemSedem * 2).coerceAtLeast(4)
                var lIdx = sim.lizaciIdx
                val rukaVraceneho = ArrayList<Karta>(kolikBere)
                repeat(kolikBere) {
                    if (lIdx < sim.lizaci.size) {
                        rukaVraceneho.add(sim.lizaci[lIdx++])
                    }
                }
                val rucePoNavratu = noveRuce.mapIndexed { i, r -> if (i == vracenyIdx) rukaVraceneho else r }
                val poradiBezVraceneho = sim.poradiDohrani.filterNot { it == vracenyIdx }

                if (novaRuka.isEmpty()) {
                    val novePoradi = poradiBezVraceneho + hrac
                    val pokracovat = PrsiEngine.maPokracovatDohravani(
                        variantaPravidel = sim.variantaPravidel,
                        pocetHracu = sim.pocetHracu,
                        ruce = rucePoNavratu,
                        poradiDohrani = novePoradi,
                        ziviHraci = sim.ziviHraci
                    )
                    val dalsi = dalsiAktivniSim(sim, vracenyIdx, rucePoNavratu, novePoradi)
                    return SimStavPrsi(
                        pocetHracu = sim.pocetHracu,
                        variantaPravidel = sim.variantaPravidel,
                        ruce = rucePoNavratu,
                        lizaci = sim.lizaci,
                        lizaciIdx = lIdx,
                        vrchniKarta = karta,
                        zvolenaBarvaSvrskem = null,
                        aktivniSedmyPocet = 0,
                        aktivniEsoStoji = false,
                        naTahu = dalsi,
                        poradiDohrani = novePoradi,
                        ziviHraci = sim.ziviHraci,
                        posledniPraveDohrany = if (pokracovat) hrac else -1,
                        jeKonec = !pokracovat
                    )
                }

                val dalsi = dalsiAktivniSim(sim, vracenyIdx, rucePoNavratu, poradiBezVraceneho)
                return SimStavPrsi(
                    pocetHracu = sim.pocetHracu,
                    variantaPravidel = sim.variantaPravidel,
                    ruce = rucePoNavratu,
                    lizaci = sim.lizaci,
                    lizaciIdx = lIdx,
                    vrchniKarta = karta,
                    zvolenaBarvaSvrskem = null,
                    aktivniSedmyPocet = 0,
                    aktivniEsoStoji = false,
                    naTahu = dalsi,
                    poradiDohrani = poradiBezVraceneho,
                    ziviHraci = sim.ziviHraci,
                    posledniPraveDohrany = -1,
                    jeKonec = false
                )
            }

            if (!PrsiEngine.maPokracovatDohravani(
                    variantaPravidel = sim.variantaPravidel,
                    pocetHracu = sim.pocetHracu,
                    ruce = noveRuce,
                    poradiDohrani = sim.poradiDohrani,
                    ziviHraci = sim.ziviHraci
                )
            ) {
                return SimStavPrsi(
                    pocetHracu = sim.pocetHracu,
                    variantaPravidel = sim.variantaPravidel,
                    ruce = noveRuce,
                    lizaci = sim.lizaci,
                    lizaciIdx = sim.lizaciIdx,
                    vrchniKarta = karta,
                    zvolenaBarvaSvrskem = novaZvolenaBarva,
                    aktivniSedmyPocet = 0,
                    aktivniEsoStoji = false,
                    naTahu = hrac,
                    poradiDohrani = sim.poradiDohrani,
                    ziviHraci = sim.ziviHraci,
                    posledniPraveDohrany = -1,
                    jeKonec = true
                )
            }
        }

        val noveSedmy = if (karta.hodnota == HodnotaKarty.R7) sim.aktivniSedmyPocet + 1 else 0
        val noveEso = karta.hodnota == HodnotaKarty.ESO

        if (novaRuka.isEmpty()) {
            val aktivniPredTahem = (0 until sim.pocetHracu).count { it !in sim.poradiDohrani }
            if (sim.variantaPravidel == VariantaPravidel.HOSPODSKA &&
                karta.hodnota == HodnotaKarty.ESO &&
                aktivniPredTahem == 2
            ) {
                val dalsi = dalsiAktivniSim(sim, hrac, noveRuce, sim.poradiDohrani)
                return SimStavPrsi(
                    pocetHracu = sim.pocetHracu,
                    variantaPravidel = sim.variantaPravidel,
                    ruce = noveRuce,
                    lizaci = sim.lizaci,
                    lizaciIdx = sim.lizaciIdx,
                    vrchniKarta = karta,
                    zvolenaBarvaSvrskem = null,
                    aktivniSedmyPocet = 0,
                    aktivniEsoStoji = true,
                    naTahu = dalsi,
                    poradiDohrani = sim.poradiDohrani,
                    ziviHraci = sim.ziviHraci,
                    posledniPraveDohrany = -1,
                    jeKonec = false
                )
            }

            val novePoradi = if (hrac in sim.poradiDohrani) sim.poradiDohrani else (sim.poradiDohrani + hrac)
            val pokracovat = PrsiEngine.maPokracovatDohravani(
                variantaPravidel = sim.variantaPravidel,
                pocetHracu = sim.pocetHracu,
                ruce = noveRuce,
                poradiDohrani = novePoradi,
                ziviHraci = sim.ziviHraci
            )
            val dalsi = dalsiAktivniSim(sim, hrac, noveRuce, novePoradi)
            val platnaPoTahu = novaZvolenaBarva ?: karta.barva
            val cekaReakcePosledniho = !pokracovat &&
                dalsi != hrac &&
                PrsiEngine.muzePosledniHracReagovatNaDohraniHospoda(
                    variantaPravidel = sim.variantaPravidel,
                    odhozenaKarta = karta,
                    platnaBarvaPoTahu = platnaPoTahu,
                    rukaDalsihoHrace = noveRuce[dalsi]
                )

            if (!pokracovat && !cekaReakcePosledniho) {
                return SimStavPrsi(
                    pocetHracu = sim.pocetHracu,
                    variantaPravidel = sim.variantaPravidel,
                    ruce = noveRuce,
                    lizaci = sim.lizaci,
                    lizaciIdx = sim.lizaciIdx,
                    vrchniKarta = karta,
                    zvolenaBarvaSvrskem = novaZvolenaBarva,
                    aktivniSedmyPocet = 0,
                    aktivniEsoStoji = false,
                    naTahu = hrac,
                    poradiDohrani = novePoradi,
                    ziviHraci = sim.ziviHraci,
                    posledniPraveDohrany = -1,
                    jeKonec = true
                )
            }

            return SimStavPrsi(
                pocetHracu = sim.pocetHracu,
                variantaPravidel = sim.variantaPravidel,
                ruce = noveRuce,
                lizaci = sim.lizaci,
                lizaciIdx = sim.lizaciIdx,
                vrchniKarta = karta,
                zvolenaBarvaSvrskem = novaZvolenaBarva,
                aktivniSedmyPocet = noveSedmy,
                aktivniEsoStoji = if (cekaReakcePosledniho) false else noveEso,
                naTahu = dalsi,
                poradiDohrani = novePoradi,
                ziviHraci = sim.ziviHraci,
                posledniPraveDohrany = if (noveEso) -1 else hrac,
                jeKonec = false
            )
        }

        val dalsi = dalsiAktivniSim(sim, hrac, noveRuce, sim.poradiDohrani)
        return SimStavPrsi(
            pocetHracu = sim.pocetHracu,
            variantaPravidel = sim.variantaPravidel,
            ruce = noveRuce,
            lizaci = sim.lizaci,
            lizaciIdx = sim.lizaciIdx,
            vrchniKarta = karta,
            zvolenaBarvaSvrskem = novaZvolenaBarva,
            aktivniSedmyPocet = noveSedmy,
            aktivniEsoStoji = noveEso,
            naTahu = dalsi,
            poradiDohrani = sim.poradiDohrani,
            ziviHraci = sim.ziviHraci,
            posledniPraveDohrany = -1,
            jeKonec = false
        )
    }

    private fun spoctiOstrovyVRuce(rukaBezSvrsku: List<Karta>): Int {
        val n = rukaBezSvrsku.size
        if (n <= 1) return n
        var navstiveno = 0
        var ostrovy = 0
        val fronta = IntArray(n)
        for (start in 0 until n) {
            if ((navstiveno and (1 shl start)) != 0) continue
            ostrovy++
            var hlava = 0
            var ocas = 0
            fronta[ocas++] = start
            navstiveno = navstiveno or (1 shl start)
            while (hlava < ocas) {
                val u = fronta[hlava++]
                val ku = rukaBezSvrsku[u]
                for (v in 0 until n) {
                    if ((navstiveno and (1 shl v)) == 0) {
                        val kv = rukaBezSvrsku[v]
                        if (ku.barva == kv.barva || ku.hodnota == kv.hodnota) {
                            navstiveno = navstiveno or (1 shl v)
                            fronta[ocas++] = v
                        }
                    }
                }
            }
        }
        return ostrovy
    }

    private fun ohodnotSimStav(
        sim: SimStavPrsi,
        idxBota: Int,
        zbyvaHloubka: Int,
        povaha: PovahaBota = PovahaBota.ROZVAZNY_TAKTIK
    ): Int {
        val poradiIdx = sim.poradiDohrani.indexOf(idxBota)
        if (poradiIdx == 0) {
            return if (sim.jeKonec) 5200 + zbyvaHloubka * 90 else 4400 + zbyvaHloubka * 70
        }
        if (poradiIdx == 1) {
            return if (sim.pocetHracu == 4) 1400 + zbyvaHloubka * 30 else 500 + zbyvaHloubka * 20
        }

        val mojeRuka = sim.ruce[idxBota]
        var mojeTrestne = 0
        for (k in mojeRuka) {
            mojeTrestne += PrsiEngine.trestnaHodnotaKartyPrsi(k.hodnota)
        }

        if (sim.jeKonec) {
            return -3500 - mojeTrestne * 8 - mojeRuka.size * 60
        }

        var minSouperKaret = 99
        var souperJednaKartaNaTahu = false
        for (p in 0 until sim.pocetHracu) {
            if (p != idxBota && p !in sim.poradiDohrani) {
                val sz = sim.ruce[p].size.coerceAtLeast(1)
                if (sz < minSouperKaret) minSouperKaret = sz
                if (sim.ruce[p].size == 1 && sim.naTahu == p && sim.aktivniSedmyPocet == 0 && !sim.aktivniEsoStoji) {
                    souperJednaKartaNaTahu = true
                }
            }
        }
        if (minSouperKaret == 99) minSouperKaret = 0

        val efektivniMojeKarty = if (mojeRuka.isEmpty() && idxBota !in sim.poradiDohrani) 1 else mojeRuka.size
        val svrsky = mojeRuka.count { it.hodnota == HodnotaKarty.SVRSEK }
        val bezSvrsku = mojeRuka.filter { it.hodnota != HodnotaKarty.SVRSEK }
        val ostrovy = spoctiOstrovyVRuce(bezSvrsku)
        val volneNepropojeneOstrovy = (ostrovy - 1 - svrsky).coerceAtLeast(0)

        val bonusDrzenehoSvrsku = when (povaha) {
            PovahaBota.OPATRNY_OBRANCE -> 100
            PovahaBota.ODVAZNY_STRELEC -> 68
            PovahaBota.ROZVAZNY_TAKTIK -> 82
        }
        val bonusDrzeneSedmy = when (povaha) {
            PovahaBota.OPATRNY_OBRANCE -> 56
            PovahaBota.ODVAZNY_STRELEC -> 28
            PovahaBota.ROZVAZNY_TAKTIK -> 40
        }
        val bonusUtokuSedmou = when (povaha) {
            PovahaBota.ODVAZNY_STRELEC -> 142
            PovahaBota.OPATRNY_OBRANCE -> 98
            PovahaBota.ROZVAZNY_TAKTIK -> 115
        }

        var skore = (minSouperKaret - efektivniMojeKarty) * 145 - efektivniMojeKarty * 55 - mojeTrestne * 2
        skore -= volneNepropojeneOstrovy * 72
        skore += svrsky * bonusDrzenehoSvrsku

        for (k in bezSvrsku) {
            if (k.hodnota == HodnotaKarty.R7) {
                skore += if (sim.variantaPravidel == VariantaPravidel.HOSPODSKA && k.barva == BarvaKarty.CERVENE) {
                    bonusDrzeneSedmy + 24
                } else {
                    bonusDrzeneSedmy
                }
            } else if (k.hodnota == HodnotaKarty.ESO) {
                skore += 32
            }
        }

        val navazujeNaStul = mojeRuka.any {
            it.hodnota == HodnotaKarty.SVRSEK ||
                it.barva == sim.platnaBarva ||
                it.hodnota == sim.vrchniKarta.hodnota
        }
        if (navazujeNaStul) skore += 36

        if (minSouperKaret == 1) skore -= 380
        if (souperJednaKartaNaTahu) skore -= 680

        if (sim.naTahu == idxBota) {
            if (sim.aktivniSedmyPocet > 0 && mojeRuka.none { it.hodnota == HodnotaKarty.R7 }) {
                skore -= sim.aktivniSedmyPocet * 210
            } else if (sim.aktivniEsoStoji && povoleneKartySim(sim, idxBota).isEmpty()) {
                skore -= 85
            } else {
                skore += 45
            }
        } else {
            if (sim.aktivniSedmyPocet > 0) skore += sim.aktivniSedmyPocet * bonusUtokuSedmou
            if (sim.aktivniEsoStoji) skore += if (povaha == PovahaBota.ODVAZNY_STRELEC) 85 else 70
        }

        return skore
    }

    private fun generujAkceSim(sim: SimStavPrsi): List<AkceBotaPrsi> {
        val hrac = sim.naTahu
        val povolene = povoleneKartySim(sim, hrac)
        if (povolene.isEmpty()) {
            return listOf(AkceBotaPrsi.LiznoutNeboStat)
        }

        val akce = ArrayList<AkceBotaPrsi>(povolene.size + 3)
        var svrsekPridan = false
        for (k in povolene) {
            if (k.hodnota == HodnotaKarty.SVRSEK) {
                if (!svrsekPridan) {
                    svrsekPridan = true
                    val zbytek = sim.ruce[hrac].filterNot { it == k }
                    if (zbytek.isEmpty()) {
                        for (b in BarvaKarty.entries) {
                            akce.add(AkceBotaPrsi.ZahratKartu(k, b))
                        }
                    } else {
                        for (b in BarvaKarty.entries) {
                            akce.add(AkceBotaPrsi.ZahratKartu(k, b))
                        }
                    }
                }
            } else {
                akce.add(AkceBotaPrsi.ZahratKartu(k, null))
            }
        }
        return akce
    }

    private fun alphaBetaPrsi(
        sim: SimStavPrsi,
        hloubka: Int,
        alfaPuv: Int,
        betaPuv: Int,
        idxBota: Int,
        citac: CitacUzluPrsi,
        povaha: PovahaBota
    ): Int {
        if (sim.jeKonec || hloubka <= 0 || citac.zbyva <= 0) {
            return ohodnotSimStav(sim, idxBota, hloubka, povaha)
        }
        if (idxBota in sim.poradiDohrani && sim.posledniPraveDohrany != idxBota) {
            return ohodnotSimStav(sim, idxBota, hloubka, povaha)
        }
        citac.zbyva--

        val akceSeznam = generujAkceSim(sim)
        val jeTahBota = sim.naTahu == idxBota
        var alfa = alfaPuv
        var beta = betaPuv

        if (jeTahBota) {
            var nej = Int.MIN_VALUE / 2
            for (akce in akceSeznam) {
                val dalsi = when (akce) {
                    is AkceBotaPrsi.LiznoutNeboStat -> simLizniNeboStuj(sim)
                    is AkceBotaPrsi.ZahratKartu -> simZahrajKartu(sim, akce.karta, akce.barvaSvrskem)
                    is AkceBotaPrsi.ZvolitBarvu -> sim
                }
                val h = alphaBetaPrsi(dalsi, hloubka - 1, alfa, beta, idxBota, citac, povaha)
                if (h > nej) nej = h
                if (nej > alfa) alfa = nej
                if (alfa >= beta) break
            }
            return nej
        } else {
            var nej = Int.MAX_VALUE / 2
            for (akce in akceSeznam) {
                val dalsi = when (akce) {
                    is AkceBotaPrsi.LiznoutNeboStat -> simLizniNeboStuj(sim)
                    is AkceBotaPrsi.ZahratKartu -> simZahrajKartu(sim, akce.karta, akce.barvaSvrskem)
                    is AkceBotaPrsi.ZvolitBarvu -> sim
                }
                val h = alphaBetaPrsi(dalsi, hloubka - 1, alfa, beta, idxBota, citac, povaha)
                if (h < nej) nej = h
                if (nej < beta) beta = nej
                if (alfa >= beta) break
            }
            return nej
        }
    }

    private fun sestavSimSvet(
        stav: StavPrsi,
        idxBota: Int,
        zamichaneNevidene: List<Karta>
    ): SimStavPrsi {
        var pos = 0
        val ruce = List(stav.pocetHracu) { p ->
            if (p == idxBota || p in stav.poradiDohrani) {
                stav.ruceHracu[p]
            } else {
                val pocet = stav.ruceHracu[p].size
                val vyrez = ArrayList<Karta>(pocet)
                repeat(pocet) {
                    if (pos < zamichaneNevidene.size) {
                        vyrez.add(zamichaneNevidene[pos++])
                    }
                }
                vyrez
            }
        }
        val lizaci = if (pos < zamichaneNevidene.size) {
            zamichaneNevidene.subList(pos, zamichaneNevidene.size)
        } else {
            emptyList()
        }
        return SimStavPrsi(
            pocetHracu = stav.pocetHracu,
            variantaPravidel = stav.variantaPravidel,
            ruce = ruce,
            lizaci = lizaci,
            lizaciIdx = 0,
            vrchniKarta = stav.vrchniKarta,
            zvolenaBarvaSvrskem = stav.zvolenaBarvaSvrskem,
            aktivniSedmyPocet = stav.aktivniSedmyPocet,
            aktivniEsoStoji = stav.aktivniEsoStoji,
            naTahu = stav.naTahu,
            poradiDohrani = stav.poradiDohrani,
            ziviHraci = stav.ziviHraci,
            posledniPraveDohrany = stav.posledniPraveDohrany,
            jeKonec = stav.jeKonec
        )
    }

    private fun provedTahLehka(stav: StavPrsi, idx: Int, nahoda: Random): StavPrsi {
        val mojeRuka = stav.ruceHracu[idx]
        if (stav.cekaNaVolbuBarvy) {
            val nejBarva = BarvaKarty.entries.maxByOrNull { b ->
                mojeRuka.count { it.barva == b && it.hodnota != HodnotaKarty.SVRSEK }
            } ?: BarvaKarty.entries[nahoda.nextInt(BarvaKarty.entries.size)]
            val zvolena = if (nahoda.nextInt(100) < 30) {
                BarvaKarty.entries[nahoda.nextInt(BarvaKarty.entries.size)]
            } else {
                nejBarva
            }
            return PrsiEngine.potvrdVolbuBarvySvrskem(stav, zvolena)
        }

        val povolene = PrsiEngine.zjistiPovoleneKarty(stav, idx).toList()
        if (povolene.isEmpty()) {
            return PrsiEngine.lizniNeboStuj(stav, idx)
        }
        val souperCekaNaPotvrzeniEsa = stav.variantaPravidel == VariantaPravidel.HOSPODSKA &&
            stav.aktivniEsoStoji &&
            (0 until stav.pocetHracu).any { it != idx && it !in stav.poradiDohrani && stav.ruceHracu[it].isEmpty() }
        if (souperCekaNaPotvrzeniEsa) {
            return PrsiEngine.lizniNeboStuj(stav, idx)
        }
        if (mojeRuka.size == 1 && povolene.size == 1) {
            val posledni = povolene.first()
            val barva = if (posledni.hodnota == HodnotaKarty.SVRSEK) posledni.barva else null
            return PrsiEngine.zahrajKartu(stav, idx, posledni, barva)
        }

        val vybrana = if (nahoda.nextInt(100) < 42) {
            povolene[nahoda.nextInt(povolene.size)]
        } else {
            povolene.firstOrNull { it.hodnota != HodnotaKarty.SVRSEK && it.hodnota != HodnotaKarty.R7 }
                ?: povolene[nahoda.nextInt(povolene.size)]
        }
        val barvaSvrsku = if (vybrana.hodnota == HodnotaKarty.SVRSEK) {
            val zbytek = mojeRuka.filterNot { it == vybrana }
            BarvaKarty.entries.maxByOrNull { b -> zbytek.count { it.barva == b } } ?: vybrana.barva
        } else {
            null
        }
        return PrsiEngine.zahrajKartu(stav, idx, vybrana, barvaSvrsku)
    }

    fun provedTah(
        stav: StavPrsi,
        obtiznost: ObtiznostBota = ObtiznostBota.TEZKA
    ): StavPrsi {
        if (stav.jeKonec) return stav
        val idx = stav.naTahu
        val mojeRuka = stav.ruceHracu[idx]
        val nahoda = Random(ziskejAktualniCasMs() xor (stav.cisloTahu.toLong() * 2654435761L))

        if (obtiznost == ObtiznostBota.LEHKA) {
            return provedTahLehka(stav, idx, nahoda)
        }

        val povaha = zjistiPovahuBota(stav.jmenaHracu.getOrElse(idx) { "" })

        val zname = HashSet<Karta>(32)
        zname.addAll(mojeRuka)
        zname.addAll(stav.odhazovaciBalicek)
        val nevideneKarty = VSECHNY_KARTY_32.filterNot { it in zname }

        val nevideneVBarve = IntArray(BarvaKarty.entries.size)
        for (k in nevideneKarty) {
            if (k.hodnota != HodnotaKarty.SVRSEK) {
                nevideneVBarve[k.barva.ordinal]++
            }
        }

        val korenoveAkce = ArrayList<AkceBotaPrsi>()
        if (stav.cekaNaVolbuBarvy) {
            for (b in BarvaKarty.entries) {
                // Pokud bot právě zavírá svrškem v hospodských pravidlech, nevolí zbytečně Červené kvůli Červené sedmě soupeře
                if (idx in stav.poradiDohrani && stav.variantaPravidel == VariantaPravidel.HOSPODSKA && b == BarvaKarty.CERVENE) {
                    continue
                }
                korenoveAkce.add(AkceBotaPrsi.ZvolitBarvu(b))
            }
            if (korenoveAkce.isEmpty()) {
                korenoveAkce.add(AkceBotaPrsi.ZvolitBarvu(BarvaKarty.KULE))
            }
        } else {
            val povolene = PrsiEngine.zjistiPovoleneKarty(stav, idx)
            if (povolene.isEmpty()) {
                return PrsiEngine.lizniNeboStuj(stav, idx)
            }
            var svrsekPridan = false
            for (k in povolene) {
                if (k.hodnota == HodnotaKarty.SVRSEK) {
                    if (!svrsekPridan) {
                        svrsekPridan = true
                        if (mojeRuka.size == 1) {
                            val bezpecnaBarva = if (stav.variantaPravidel == VariantaPravidel.HOSPODSKA && k.barva == BarvaKarty.CERVENE) {
                                BarvaKarty.KULE
                            } else {
                                k.barva
                            }
                            korenoveAkce.add(AkceBotaPrsi.ZahratKartu(k, bezpecnaBarva))
                        } else {
                            for (b in BarvaKarty.entries) {
                                korenoveAkce.add(AkceBotaPrsi.ZahratKartu(k, b))
                            }
                        }
                    }
                } else {
                    korenoveAkce.add(AkceBotaPrsi.ZahratKartu(k, null))
                }
            }
        }

        if (korenoveAkce.size == 1) {
            return aplikujKorenovouAkci(stav, idx, korenoveAkce.first())
        }

        val jeMistr = obtiznost == ObtiznostBota.TEZKA
        val pocetSvetu = if (jeMistr) 28 else 8
        val hloubka = if (jeMistr) {
            if (stav.pocetHracu == 2 && mojeRuka.size <= 5) 7
            else if (mojeRuka.size <= 4) 6
            else 5
        } else {
            3
        }
        val rozpocetNaAkci = if (jeMistr) 560 else 140
        val michaci = nevideneKarty.toMutableList()
        val souctySkore = DoubleArray(korenoveAkce.size)

        val dalsiIdx = PrsiEngine.najdiDalsihoAktivnihoHrace(idx, stav.pocetHracu, stav.ruceHracu, stav.poradiDohrani)
        val maskaDalsiho = if (jeMistr) stav.chybejiciBarvyMaska.getOrElse(dalsiIdx) { 0 } else 0

        repeat(pocetSvetu) {
            var vybranySim: SimStavPrsi? = null
            val maxPokusuMasky = if (jeMistr) 4 else 1
            for (pokus in 0 until maxPokusuMasky) {
                michaci.shuffle(nahoda)
                val simKandidat = sestavSimSvet(stav, idx, michaci)
                if (pokus == maxPokusuMasky - 1 || !jeMistr) {
                    vybranySim = simKandidat
                    break
                }
                var porusujeMasku = false
                for (p in 0 until stav.pocetHracu) {
                    if (p == idx || p in stav.poradiDohrani) continue
                    val m = stav.chybejiciBarvyMaska.getOrElse(p) { 0 }
                    if (m == 0) continue
                    val rukaP = simKandidat.ruce[p]
                    if ((m and PRSI_BIT_BEZ_SVRSKU) != 0 && rukaP.any { it.hodnota == HodnotaKarty.SVRSEK }) {
                        porusujeMasku = true
                        break
                    }
                    if ((m and PRSI_BIT_BEZ_ESA) != 0 && rukaP.any { it.hodnota == HodnotaKarty.ESO }) {
                        porusujeMasku = true
                        break
                    }
                    for (b in BarvaKarty.entries) {
                        if ((m and (1 shl b.ordinal)) != 0 && rukaP.count { it.barva == b } >= 2) {
                            porusujeMasku = true
                            break
                        }
                    }
                    if (porusujeMasku) break
                }
                if (!porusujeMasku) {
                    vybranySim = simKandidat
                    break
                }
            }

            val zakladSim = vybranySim ?: sestavSimSvet(stav, idx, michaci)
            for ((aIdx, akce) in korenoveAkce.withIndex()) {
                val poAkci = when (akce) {
                    is AkceBotaPrsi.ZvolitBarvu -> {
                        val d = dalsiAktivniSim(zakladSim, idx, zakladSim.ruce, zakladSim.poradiDohrani)
                        SimStavPrsi(
                            pocetHracu = zakladSim.pocetHracu,
                            variantaPravidel = zakladSim.variantaPravidel,
                            ruce = zakladSim.ruce,
                            lizaci = zakladSim.lizaci,
                            lizaciIdx = zakladSim.lizaciIdx,
                            vrchniKarta = zakladSim.vrchniKarta,
                            zvolenaBarvaSvrskem = akce.barva,
                            aktivniSedmyPocet = 0,
                            aktivniEsoStoji = false,
                            naTahu = d,
                            poradiDohrani = zakladSim.poradiDohrani,
                            ziviHraci = zakladSim.ziviHraci,
                            posledniPraveDohrany = zakladSim.posledniPraveDohrany,
                            jeKonec = false
                        )
                    }
                    is AkceBotaPrsi.ZahratKartu -> simZahrajKartu(zakladSim, akce.karta, akce.barvaSvrskem)
                    is AkceBotaPrsi.LiznoutNeboStat -> simLizniNeboStuj(zakladSim)
                }
                val citac = CitacUzluPrsi(rozpocetNaAkci)
                val hodnota = alphaBetaPrsi(
                    sim = poAkci,
                    hloubka = hloubka - 1,
                    alfaPuv = Int.MIN_VALUE / 2,
                    betaPuv = Int.MAX_VALUE / 2,
                    idxBota = idx,
                    citac = citac,
                    povaha = povaha
                )
                souctySkore[aIdx] += hodnota.toDouble()
            }
        }

        var nejIdx = 0
        var nejCelkem = Double.NEGATIVE_INFINITY
        for ((aIdx, akce) in korenoveAkce.withIndex()) {
            val prumer = souctySkore[aIdx] / pocetSvetu.toDouble()
            val cilovaBarva = when (akce) {
                is AkceBotaPrsi.ZvolitBarvu -> akce.barva
                is AkceBotaPrsi.ZahratKartu -> akce.barvaSvrskem ?: akce.karta.barva
                is AkceBotaPrsi.LiznoutNeboStat -> stav.aktualniPlatnaBarva
            }
            val vyhladoveniBonus = if (jeMistr) {
                val dalsiMaJednu = stav.ruceHracu.getOrNull(dalsiIdx)?.size == 1
                val vahaMasky = if (dalsiMaJednu) 42.0 else 22.0
                (6 - nevideneVBarve[cilovaBarva.ordinal]).coerceAtLeast(0) * 9.0 +
                    if ((maskaDalsiho and (1 shl cilovaBarva.ordinal)) != 0) vahaMasky else 0.0
            } else {
                0.0
            }
            val celkem = prumer + vyhladoveniBonus
            if (celkem > nejCelkem) {
                nejCelkem = celkem
                nejIdx = aIdx
            }
        }

        return aplikujKorenovouAkci(stav, idx, korenoveAkce[nejIdx])
    }

    private fun aplikujKorenovouAkci(stav: StavPrsi, idx: Int, akce: AkceBotaPrsi): StavPrsi {
        return when (akce) {
            is AkceBotaPrsi.LiznoutNeboStat -> PrsiEngine.lizniNeboStuj(stav, idx)
            is AkceBotaPrsi.ZvolitBarvu -> PrsiEngine.potvrdVolbuBarvySvrskem(stav, akce.barva)
            is AkceBotaPrsi.ZahratKartu -> PrsiEngine.zahrajKartu(stav, idx, akce.karta, akce.barvaSvrskem)
        }
    }
}
