package cz.mares.ceskekarty

import kotlin.math.abs
import kotlin.math.roundToInt

internal data class KriteriumPremiovychBodu(
    val popis: String,
    val bodySVynosem: Int,
    val bodyBezVynosu: Int,
    val vyjimkaOstreBezVynosu: Boolean = false
)

internal data class VysledekPremiovychBodu(
    val bodyHracuPb: List<Int>,
    val rozpisPolozek: List<String>
)

internal object MariasSvazovaPravidla {

    const val LIMIT_JEDNOTEK_NA_OBRANCE = 500

    fun vahaDrazbySvazova(zavazek: ZavazekMariase): Int {
        return when (zavazek) {
            ZavazekMariase.HRA -> 1
            ZavazekMariase.HRA_A_SEDMA -> 2
            ZavazekMariase.STO -> 3
            ZavazekMariase.STO_A_SEDMA -> 4
            ZavazekMariase.BETL -> 5
            ZavazekMariase.DURCH -> 6
            ZavazekMariase.HRA_A_DVE_SEDMY -> 7
            ZavazekMariase.STO_A_DVE_SEDMY -> 8
        }
    }

    val poradiDrazbySvazove: List<ZavazekMariase> =
        ZavazekMariase.entries.sortedBy { vahaDrazbySvazova(it) }

    fun urciPomocnouBarvuProDveSedmy(ruka10: List<Karta>, trumf: BarvaKarty?): BarvaKarty? {
        if (trumf == null) return null
        val kandidati = ruka10
            .filter { it.hodnota == HodnotaKarty.R7 && it.barva != trumf }
            .map { it.barva }
            .distinct()
        if (kandidati.isEmpty()) return null
        return kandidati.maxByOrNull { barva ->
            val vBarve = ruka10.filter { it.barva == barva }
            vBarve.size * 20 + vBarve.sumOf { it.hodnota.silaMarias }
        }
    }

    /**
     * Čl. IV odst. 5 a Čl. VII odst. 1 Obecných pravidel ČSM:
     * Do potřebné hranice 100 bodů u hlášeného Sta se započítává jen jedna hláška
     * (u Voleného mariáše první nahlášená hláška forhonta, u Licitovaného nejvyšší nahlášená hláška forhonta).
     */
    fun jedinaHlaskaDoZakladuSta(
        rezimMariase: RezimMariase,
        trumf: BarvaKarty?,
        hlaskyForhontCelkem: Int,
        nahlasenaMaskaForhont: Int,
        prvniHlaskaForhonta: Int
    ): Int {
        if (hlaskyForhontCelkem <= 0) return 0
        if (rezimMariase == RezimMariase.VOLENY && prvniHlaskaForhonta > 0) {
            return prvniHlaskaForhonta
        }
        if (trumf != null && (nahlasenaMaskaForhont and (1 shl trumf.ordinal)) != 0) {
            return 40
        }
        return if (hlaskyForhontCelkem >= 40 && nahlasenaMaskaForhont == 0) 40 else 20
    }

    fun maObranceCtyriAPomocne(ruceObrany: List<List<Karta>>, pomocnaBarva: BarvaKarty?): Boolean {
        if (pomocnaBarva == null) return false
        return ruceObrany.any { ruka -> ruka.count { it.barva == pomocnaBarva } >= 4 }
    }

    /**
     * Čl. IV odst. 11 Obecných pravidel ČSM:
     * Hlášená Sedma (i v pomocné barvě) smí být odehrána až jako poslední karta dané barvy na ruce
     * a to až v posledním (resp. předposledním) zdvihu, pokud to povinnost přiznat/přebít dovoluje.
     */
    fun omezPovoleneKartyProHlaseneSedmy(
        stav: StavMarias,
        indexHrace: Int,
        zakladniPovolene: Set<Karta>
    ): Set<Karta> {
        if (stav.variantaPravidel != VariantaPravidel.SVAZOVA) return zakladniPovolene
        if (indexHrace != stav.indexForhonta || !stav.zavazek.hlasiSedmu) return zakladniPovolene
        if (zakladniPovolene.size <= 1) return zakladniPovolene

        val trumf = stav.trumf ?: return zakladniPovolene
        val trumfSedma = Karta(trumf, HodnotaKarty.R7)
        val pomocnaSedma = if (stav.zavazek.hlasiDveSedmy && stav.pomocnaBarva != null) {
            Karta(stav.pomocnaBarva, HodnotaKarty.R7)
        } else {
            null
        }

        var filtrovane = zakladniPovolene

        // 1) Trumfová sedma nesmí jít dříve než v 10. zdvihu (a dokud je v ruce jiný povolený trumf/karta)
        if (stav.cisloStychu < 10 && trumfSedma in filtrovane) {
            val bezTrumf7 = filtrovane - trumfSedma
            if (bezTrumf7.isNotEmpty()) {
                filtrovane = bezTrumf7
            }
        }

        // 2) Pomocná sedma nesmí jít, dokud je v povolených jiná karta pomocné barvy, ani před 9. zdvihem
        if (pomocnaSedma != null && pomocnaSedma in filtrovane) {
            val jinePomocne = filtrovane.filter { it.barva == pomocnaSedma.barva && it != pomocnaSedma }
            if (jinePomocne.isNotEmpty()) {
                filtrovane = filtrovane - pomocnaSedma
            } else if (stav.cisloStychu < 9) {
                val bezPomocne7 = filtrovane - pomocnaSedma
                if (bezPomocne7.isNotEmpty()) {
                    filtrovane = bezPomocne7
                }
            }
        }

        return filtrovane.ifEmpty { zakladniPovolene }
    }

    /**
     * Svazový výpočet základních jednotek na jednoho obránce dle Čl. V Obecných pravidel ČSM
     * a Čl. I Pravidel soutěžního licitovaného mariáše (se stropem 500× základ).
     */
    fun spoctiJednotkyForhontaSvazove(
        rezimMariase: RezimMariase,
        zavazek: ZavazekMariase,
        trumf: BarvaKarty?,
        nasobekFlekHra: Int,
        nasobekFlekSedma: Int,
        bodyKaretForhont: Int,
        bodyKaretObrana: Int,
        bodyTalonu: Int,
        hlaskyForhont: Int,
        hlaskyObrana: Int,
        jednaHlaskaDoZakladuSta: Int,
        stav9Sedma: Int,
        stav10Sedma: Int,
        pocetStychuForhont: Int,
        pocetStychuObrana: Int,
        ctyriPomocneProti: Boolean = false
    ): Int {
        if (zavazek == ZavazekMariase.BETL) {
            val s = 15 * nasobekFlekHra
            val vysl = if (pocetStychuForhont == 0) s else -s
            return vysl.coerceIn(-LIMIT_JEDNOTEK_NA_OBRANCE, LIMIT_JEDNOTEK_NA_OBRANCE)
        }
        if (zavazek == ZavazekMariase.DURCH) {
            val s = 30 * nasobekFlekHra
            val vysl = if (pocetStychuObrana == 0) s else -s
            return vysl.coerceIn(-LIMIT_JEDNOTEK_NA_OBRANCE, LIMIT_JEDNOTEK_NA_OBRANCE)
        }

        val cervene = if (trumf == BarvaKarty.CERVENE) 2 else 1
        // Dle Čl. III odst. 3 ČSM náleží body za hlášku hráči, který ji nahlásil z ruky (bez podmínky zdvihu)
        val celkemSVsemiHlaskamiF = bodyKaretForhont + hlaskyForhont
        val celkemO = bodyKaretObrana + bodyTalonu + hlaskyObrana
        var jednotky = 0

        if (zavazek.hlasiSto) {
            val zakladF = bodyKaretForhont + jednaHlaskaDoZakladuSta
            val vyflekovanaSazbaSta = 4 * cervene * nasobekFlekHra
            if (zakladF >= 100) {
                val desitkyNadSto = (celkemSVsemiHlaskamiF - 100) / 10
                jednotky += vyflekovanaSazbaSta * (1 + desitkyNadSto)
            } else {
                val chybejiciDesitky = (100 - zakladF) / 10
                val desitkyHlasekObrany = hlaskyObrana / 10
                jednotky -= vyflekovanaSazbaSta * (1 + chybejiciDesitky + desitkyHlasekObrany)
            }
        } else if (!zavazek.hlasiDveSedmy) {
            // Závazek Hra nebo Hra a Sedma (u Samostatných Dvou sedem bez Sta se Hra v ČSM neúčtuje zvlášť, u nás je HRA_A_DVE_SEDMY = Dvě sedmy)
            val vyhraHry = celkemSVsemiHlaskamiF > celkemO
            val sazbaHry = 1 * cervene * nasobekFlekHra
            val sazbaTichehoSta = 2 * sazbaHry
            if (vyhraHry && celkemSVsemiHlaskamiF >= 100) {
                val desitkyNadSto = (celkemSVsemiHlaskamiF - 100) / 10
                jednotky += sazbaTichehoSta * (1 + desitkyNadSto)
            } else if (!vyhraHry && celkemO >= 100) {
                val desitkyNadSto = (celkemO - 100) / 10
                jednotky -= sazbaTichehoSta * (1 + desitkyNadSto)
            } else {
                jednotky += if (vyhraHry) sazbaHry else -sazbaHry
            }
        }

        if (zavazek.hlasiDveSedmy) {
            val uhralObe = !ctyriPomocneProti && stav9Sedma == 1 && stav10Sedma == 1
            val sazba2x7 = 40 * cervene * nasobekFlekSedma
            jednotky += if (uhralObe) sazba2x7 else -sazba2x7
        } else if (zavazek.hlasiSedmu) {
            val uhral7 = stav10Sedma == 1
            val sazba7 = 2 * cervene * nasobekFlekSedma
            jednotky += if (uhral7) sazba7 else -sazba7
        } else {
            // Tichá sedma u závazku Hra nebo Sto (poloviční sazba oproti hlášené Sedmě = 1 * cervene)
            val sazbaTiche7 = 1 * cervene
            when (stav10Sedma) {
                1, -2 -> jednotky += sazbaTiche7
                -1, 2 -> jednotky -= sazbaTiche7
            }
        }

        val jeZvysenyLimit = rezimMariase == RezimMariase.LICITOVANY &&
            (nasobekFlekHra >= 4 || nasobekFlekSedma >= 4)
        val strop = if (jeZvysenyLimit) 750 else LIMIT_JEDNOTEK_NA_OBRANCE
        return jednotky.coerceIn(-strop, strop)
    }

    // =========================================================================
    // KONTROLA LOŽENÝCH HER A VÝPOČET PRÉMIOVÝCH BODŮ (PB) DLE TABULKY ČSM
    // =========================================================================

    private fun jeBarvaZabetlovana(kartyVBarve: List<Karta>): Boolean {
        if (kartyVBarve.isEmpty()) return true
        val serazeneSily = kartyVBarve.map { it.hodnota.silaBetlDurch }.sorted()
        // Nejnižší síly v Betlu/Durchu jsou 7(1), 8(2), 9(3), 10(4), J(5), Q(6), K(7), A(8)
        // Barva je 100% nechytnutelná, pokud tvoří nepřerušenou řadu od sedmičky (1..k)
        for (i in serazeneSily.indices) {
            if (serazeneSily[i] != i + 1) return false
        }
        return true
    }

    private fun jeBarvaLozenaProDurch(kartyVBarve: List<Karta>): Boolean {
        if (kartyVBarve.isEmpty()) return true
        val silyShora = kartyVBarve.map { it.hodnota.silaBetlDurch }.sortedDescending()
        val zbyvaUrukouSouperu = 8 - kartyVBarve.size
        if (zbyvaUrukouSouperu <= 0) return true
        // Aby soupeř nikdy nemohl přebít, musíme držet souvislou řadu nejvyšších karet od Esa (8, 7, 6...)
        // alespoň v délce min(kartyVBarve.size, zbyvaUrukouSouperu) — pokud držíme míň karet než soupeři, musí jít všechny od Esa dolů
        for (i in silyShora.indices) {
            if (silyShora[i] != 8 - i) {
                // Pokud jsme už vyčerpali všechny karty soupeřů v této barvě (např. držíme A,K,Q,J,9 = 5 karet, venku jsou jen 3 karty 10,8,7 -> A,K,Q je vybije, ale pokud držíme 9 a venku je 10, na 4. kole by 10 brala!)
                return i >= zbyvaUrukouSouperu && kartyVBarve.size <= i
            }
        }
        return true
    }

    private fun jeLozenaTrumfovaHraNeboSedma(ruka10: List<Karta>, trumf: BarvaKarty): Boolean {
        val trumfy = ruka10.filter { it.barva == trumf }
        val ciziTrumfyMax = 8 - trumfy.size
        // Kontrola, zda trumfy tvoří nepřerušený vršek od Esa (silaMarias: A=8, 10=7, K=6, Q=5, J=4, 9=3, 8=2, 7=1)
        val trumfSily = trumfy.map { it.hodnota.silaMarias }.sortedDescending()
        var vrchnichTrumfu = 0
        for (i in trumfSily.indices) {
            if (trumfSily[i] == 8 - i) vrchnichTrumfu++ else break
        }
        if (vrchnichTrumfu < ciziTrumfyMax) return false
        // Vedlejší karty mimo trumfy musejí být jen neporazitelné vršky od Esa
        for (b in BarvaKarty.entries) {
            if (b == trumf) continue
            val vedlejsi = ruka10.filter { it.barva == b }.map { it.hodnota.silaMarias }.sortedDescending()
            for (i in vedlejsi.indices) {
                if (vedlejsi[i] != 8 - i) return false
            }
        }
        return true
    }

    fun spoctiPremioveBody(stav: StavMarias): VysledekPremiovychBodu {
        val nulove = VysledekPremiovychBodu(List(3) { 0 }, emptyList())
        if (stav.variantaPravidel != VariantaPravidel.SVAZOVA || stav.pocetHracu != 3) return nulove

        val fh = stav.indexForhonta
        val ruka10 = stav.rukaForhontaPoTalonu.ifEmpty { stav.ruceHracu.getOrElse(fh) { emptyList() } }
        // Dle Čl. II odst. 11 Pravidel ČSM se karty odložené do talonu pro účely PB přičítají ke kartám v ruce
        val list12 = if (stav.rukaForhontaPredTalonem.size == 12) {
            stav.rukaForhontaPredTalonem
        } else {
            ruka10 + stav.talon
        }
        val sVynosem = MariasEngine.kdoVynasiPrvniStych(stav) == fh
        val bodyPb = MutableList(3) { 0 }
        val rozpis = ArrayList<String>()

        // 1) BETL
        if (stav.zavazek == ZavazekMariase.BETL) {
            val uhralBetl = stav.pocetStychuForhont == 0
            if (uhralBetl) {
                val lozenyBetl = BarvaKarty.entries.all { b -> jeBarvaZabetlovana(ruka10.filter { it.barva == b }) }
                if (!lozenyBetl) {
                    var pbBetl = 0
                    for (b in BarvaKarty.entries) {
                        val vBarve12 = list12.filter { it.barva == b }
                        if (vBarve12.isEmpty() || jeBarvaZabetlovana(vBarve12)) continue
                        val maEso = Karta(b, HodnotaKarty.ESO) in vBarve12
                        if (maEso) {
                            // Pozn. 1: Za nebetlovaného šesteráka s esem náleží 10 PB za chytající eso (bez dalších 5 PB)
                            pbBetl += 10
                            rozpis.add("Chytající eso (${b.ceskyNazev}): +10 PB")
                        } else if (vBarve12.size >= 6) {
                            // Pozn. 2: Šesterák s chytákem v jedné barvě (pokud neodložil chyták do talonu, když šlo odložit jinou)
                            val vBarve10 = ruka10.filter { it.barva == b }
                            val odlozilZBarvy = stav.talon.any { it.barva == b }
                            val mohlOdlozitJinou = list12.count { it.barva != b } >= 2
                            if (!jeBarvaZabetlovana(vBarve10) && !(odlozilZBarvy && mohlOdlozitJinou)) {
                                pbBetl += 5
                                rozpis.add("Šesterák s chytákem (${b.ceskyNazev}): +5 PB")
                            }
                        }
                    }
                    bodyPb[fh] += pbBetl
                }
            } else if (stav.kdoDalPrvniFlekHry in 0..2 && stav.kdoDalPrvniFlekHry != fh) {
                val flekujici = stav.kdoDalPrvniFlekHry
                val poradiObrance = if (flekujici == (fh + 1) % 3) 0 else 1
                val rukaObr = stav.ruceObranyNaZacatku.getOrNull(poradiObrance)
                if (rukaObr != null && rukaObr.isNotEmpty()) {
                    val pocetBarevVKarte = BarvaKarty.entries.count { b -> rukaObr.any { it.barva == b } }
                    if (pocetBarevVKarte in 2..3) {
                        bodyPb[flekujici] += 10
                        rozpis.add("Úspěšný flek na Betla na $pocetBarevVKarte barvy (${stav.jmenaHracu[flekujici]}): +10 PB")
                    }
                }
            }
            return VysledekPremiovychBodu(bodyPb, rozpis)
        }

        // 2) DURCH
        if (stav.zavazek == ZavazekMariase.DURCH) {
            val uhralDurch = stav.pocetStychuObrana == 0
            if (uhralDurch) {
                val lozenyDurch = BarvaKarty.entries.all { b -> jeBarvaLozenaProDurch(ruka10.filter { it.barva == b }) }
                if (!lozenyDurch) {
                    var nelozeneBarvy = 0
                    for (b in BarvaKarty.entries) {
                        val predTalonemVBarve = list12.filter { it.barva == b }
                        if (predTalonemVBarve.isNotEmpty() && !jeBarvaLozenaProDurch(predTalonemVBarve)) {
                            nelozeneBarvy++
                        }
                    }
                    if (nelozeneBarvy > 0) {
                        val pb = nelozeneBarvy * 5
                        bodyPb[fh] += pb
                        rozpis.add("Durch — $nelozeneBarvy neložené barvy před talonem: +$pb PB")
                    }
                }
            } else if (stav.kdoDalPrvniFlekHry in 0..2 && stav.kdoDalPrvniFlekHry != fh) {
                val flekujici = stav.kdoDalPrvniFlekHry
                val poradiObrance = if (flekujici == (fh + 1) % 3) 0 else 1
                val rukaObr = stav.ruceObranyNaZacatku.getOrNull(poradiObrance)
                if (rukaObr != null && rukaObr.isNotEmpty()) {
                    // Chyták v Durchu = Eso, krytý Král (2+), krytý Svršek (3+), krytá 10 (4+)
                    val chytaciBarvy = BarvaKarty.entries.filter { b ->
                        val vb = rukaObr.filter { it.barva == b }
                        Karta(b, HodnotaKarty.ESO) in vb ||
                            (vb.size >= 2 && Karta(b, HodnotaKarty.KRAL) in vb) ||
                            (vb.size >= 3 && Karta(b, HodnotaKarty.SVRSEK) in vb) ||
                            (vb.size >= 4 && Karta(b, HodnotaKarty.R10) in vb)
                    }
                    if (chytaciBarvy.size in 1..2) {
                        val dvePlonkovaEsa = chytaciBarvy.size == 2 && chytaciBarvy.all { b ->
                            val vb = rukaObr.filter { it.barva == b }
                            vb.size == 1 && vb.first().hodnota == HodnotaKarty.ESO
                        }
                        if (!dvePlonkovaEsa) {
                            bodyPb[flekujici] += 10
                            rozpis.add("Úspěšný flek na Durcha (${stav.jmenaHracu[flekujici]}): +10 PB")
                        }
                    }
                }
            }
            return VysledekPremiovychBodu(bodyPb, rozpis)
        }

        // 3) TRUMFOVÉ ZÁVAZKY (Sedma, Sto, Sto a Sedma, Dvě sedmy, Dvě sedmy a Sto)
        val trumf = stav.trumf ?: return nulove
        if (ruka10.isNotEmpty() && jeLozenaTrumfovaHraNeboSedma(ruka10, trumf)) {
            return nulove
        }

        val trumfy12 = list12.filter { it.barva == trumf }
        val pocetTrumfu = trumfy12.size
        val maTrumfEso = Karta(trumf, HodnotaKarty.ESO) in trumfy12
        val maTrumf10 = Karta(trumf, HodnotaKarty.R10) in trumfy12
        val maTrumfHlasku = Karta(trumf, HodnotaKarty.SVRSEK) in trumfy12 && Karta(trumf, HodnotaKarty.KRAL) in trumfy12

        val jednaHlaska = jedinaHlaskaDoZakladuSta(
            rezimMariase = stav.rezimMariase,
            trumf = trumf,
            hlaskyForhontCelkem = stav.hlaskyForhont,
            nahlasenaMaskaForhont = stav.nahlaseneHlaskyMaska.getOrElse(fh) { 0 },
            prvniHlaskaForhonta = stav.prvniHlaskaForhonta
        )
        val uhralSto = stav.zavazek.hlasiSto && (stav.bodyKaretForhont + jednaHlaska >= 100)
        val uhralSedmu = stav.zavazek.hlasiSedmu && !stav.zavazek.hlasiDveSedmy && stav.stavPoslednihoStychuSedma == 1
        val ctyriPomocneProti = maObranceCtyriAPomocne(stav.ruceObranyNaZacatku, stav.pomocnaBarva)
        val uhralDveSedmy = stav.zavazek.hlasiDveSedmy &&
            !ctyriPomocneProti &&
            stav.stavDevatehoStychuSedma == 1 &&
            stav.stavPoslednihoStychuSedma == 1

        val kriteria = ArrayList<KriteriumPremiovychBodu>()

        // A) Samostatná Sedma bez Sta
        if (stav.zavazek == ZavazekMariase.HRA_A_SEDMA && uhralSedmu) {
            when (pocetTrumfu) {
                3 -> kriteria.add(KriteriumPremiovychBodu("Sedma na 3 trumfy", 5, 7))
                2 -> kriteria.add(KriteriumPremiovychBodu("Sedma na 2 trumfy", 10, 14))
                1 -> kriteria.add(KriteriumPremiovychBodu("Sedma na 1 trumf", 20, 28))
            }
        }

        // B) Hlášené a uhrané Sto (samostatně, se Sedmou i se Dvěma sedmami)
        val nasobekPulDruhehoStoASedma = stav.zavazek == ZavazekMariase.STO_A_SEDMA &&
            uhralSto && uhralSedmu && pocetTrumfu <= 4

        if (uhralSto) {
            when {
                pocetTrumfu in 5..6 && !maTrumfEso && !maTrumf10 ->
                    kriteria.add(KriteriumPremiovychBodu("Sto na $pocetTrumfu trumfů bez obou ostrých", 9, 12))
                pocetTrumfu == 4 -> {
                    when {
                        maTrumfEso && maTrumf10 ->
                            kriteria.add(
                                KriteriumPremiovychBodu(
                                    popis = "Sto na 4 trumfy s oběma ostrými",
                                    bodySVynosem = 0,
                                    bodyBezVynosu = 10,
                                    vyjimkaOstreBezVynosu = stav.zavazek == ZavazekMariase.STO_A_DVE_SEDMY && uhralDveSedmy
                                )
                            )
                        maTrumfEso && !maTrumf10 ->
                            kriteria.add(KriteriumPremiovychBodu("Sto na 4 trumfy bez trumfové 10", 10, 12))
                        !maTrumfEso && maTrumf10 ->
                            kriteria.add(KriteriumPremiovychBodu("Sto na 4 trumfy bez trumfového esa", 12, 16))
                        else ->
                            kriteria.add(KriteriumPremiovychBodu("Sto na 4 trumfy bez obou ostrých", 18, 24))
                    }
                    if (!maTrumfHlasku) {
                        kriteria.add(KriteriumPremiovychBodu("Bonifikace za Sto na 4 trumfy na netrumfovou hlášku", 8, 8))
                    }
                }
                pocetTrumfu == 3 -> {
                    when {
                        maTrumfEso && maTrumf10 ->
                            kriteria.add(KriteriumPremiovychBodu("Sto na 3 trumfy s oběma ostrými", 16, 20))
                        maTrumfEso && !maTrumf10 ->
                            kriteria.add(KriteriumPremiovychBodu("Sto na 3 trumfy bez trumfové 10", 20, 24))
                        !maTrumfEso && maTrumf10 ->
                            kriteria.add(KriteriumPremiovychBodu("Sto na 3 trumfy bez trumfového esa", 24, 32))
                        else ->
                            kriteria.add(KriteriumPremiovychBodu("Sto na 3 trumfy bez obou ostrých", 36, 48))
                    }
                    if (!maTrumfHlasku) {
                        kriteria.add(KriteriumPremiovychBodu("Bonifikace za Sto na 3 trumfy na netrumfovou hlášku", 16, 16))
                    }
                }
                pocetTrumfu == 2 -> {
                    when {
                        maTrumfEso && maTrumf10 ->
                            kriteria.add(KriteriumPremiovychBodu("Sto na 2 trumfy s oběma ostrými", 32, 40))
                        maTrumfEso && !maTrumf10 ->
                            kriteria.add(KriteriumPremiovychBodu("Sto na 2 trumfy bez trumfové 10", 40, 48))
                        !maTrumfEso && maTrumf10 ->
                            kriteria.add(KriteriumPremiovychBodu("Sto na 2 trumfy bez trumfového esa", 48, 64))
                        else ->
                            kriteria.add(KriteriumPremiovychBodu("Sto na 2 trumfy bez obou ostrých", 72, 96))
                    }
                    if (!maTrumfHlasku) {
                        kriteria.add(KriteriumPremiovychBodu("Bonifikace za Sto na 2 trumfy na netrumfovou hlášku", 32, 32))
                    }
                }
                pocetTrumfu == 1 -> {
                    if (maTrumfEso) {
                        kriteria.add(KriteriumPremiovychBodu("Sto na 1 trumf (eso)", 80, 96))
                    } else if (maTrumf10) {
                        kriteria.add(KriteriumPremiovychBodu("Sto na 1 trumf (desítku)", 96, 128))
                    }
                    if (!maTrumfHlasku) {
                        kriteria.add(KriteriumPremiovychBodu("Bonifikace za Sto na 1 trumf na netrumfovou hlášku", 64, 64))
                    }
                }
            }
        }

        // C) Dvě sedmy
        if (uhralDveSedmy) {
            val pomBarva = stav.pomocnaBarva
            val pomocne12 = if (pomBarva != null) list12.filter { it.barva == pomBarva } else emptyList()
            val pocetPomocnych = pomocne12.size
            val seStem = stav.zavazek == ZavazekMariase.STO_A_DVE_SEDMY && uhralSto

            if (pocetPomocnych == 4) {
                if (seStem) {
                    kriteria.add(KriteriumPremiovychBodu("2×7 se Stem na 4 pomocné", 24, 30))
                } else {
                    kriteria.add(KriteriumPremiovychBodu("2×7 na 4 pomocné", 20, 24))
                }
            }

            when (pocetTrumfu) {
                4 -> {
                    // Pozn. 4: Nárok na PB za hru s výnosem není, měl-li aktér k sedmě 3 nejvyšší trumfy (A,10,K), 6 uzavřených pomocných a obě další esa
                    val ma3NejTrumfy = maTrumfEso && maTrumf10 && Karta(trumf, HodnotaKarty.KRAL) in trumfy12
                    val sestUzavrenychPom = pocetPomocnych >= 6 && pomBarva != null && jeBarvaLozenaProDurch(pomocne12)
                    val obeDalsiEsa = BarvaKarty.entries
                        .filter { it != trumf && it != pomBarva }
                        .all { b -> Karta(b, HodnotaKarty.ESO) in list12 }
                    val vylukaPozn4 = sVynosem && ma3NejTrumfy && sestUzavrenychPom && obeDalsiEsa

                    if (!vylukaPozn4) {
                        if (seStem) {
                            kriteria.add(KriteriumPremiovychBodu("2×7 se Stem na 4 trumfy", 40, 60))
                        } else {
                            kriteria.add(KriteriumPremiovychBodu("2×7 na 4 trumfy", 30, 45))
                        }
                    }
                    // Pozn. 5: Bonifikace s výnosem se nevztahuje na případ, kdy má aktér všech 8 pomocných
                    if (!maTrumfEso && !(sVynosem && pocetPomocnych >= 8)) {
                        kriteria.add(KriteriumPremiovychBodu("Bonifikace 2×7 na 4 trumfy bez esa", 10, 10))
                    }
                }
                3 -> {
                    if (seStem) {
                        kriteria.add(KriteriumPremiovychBodu("2×7 se Stem na 3 trumfy", 80, 120))
                    } else {
                        kriteria.add(KriteriumPremiovychBodu("2×7 na 3 trumfy", 60, 90))
                    }
                    if (!maTrumfEso) {
                        kriteria.add(KriteriumPremiovychBodu("Bonifikace 2×7 na 3 trumfy bez esa", 20, 20))
                    }
                }
                2 -> {
                    if (seStem) {
                        kriteria.add(KriteriumPremiovychBodu("2×7 se Stem na 2 trumfy", 160, 240))
                    } else {
                        kriteria.add(KriteriumPremiovychBodu("2×7 na 2 trumfy", 120, 180))
                    }
                    if (!maTrumfEso) {
                        kriteria.add(KriteriumPremiovychBodu("Bonifikace 2×7 na 2 trumfy bez esa", 40, 40))
                    }
                }
            }
        }

        if (kriteria.isEmpty()) return nulove

        // Prováděcí ustanovení ČSM: Zvýšené PB za hru bez výnosu lze započítat jen u kritéria s nejvyšším bodovým ohodnocením
        val indexHlavnihoBezVynosu = if (!sVynosem) {
            kriteria.indices.maxByOrNull { idx -> kriteria[idx].bodyBezVynosu } ?: -1
        } else {
            -1
        }

        var zakladniSoucetPb = 0
        for ((idx, kr) in kriteria.withIndex()) {
            val pouzitBezVynosu = !sVynosem && (idx == indexHlavnihoBezVynosu || kr.vyjimkaOstreBezVynosu)
            val hodnota = if (pouzitBezVynosu) kr.bodyBezVynosu else kr.bodySVynosem
            if (hodnota > 0) {
                zakladniSoucetPb += hodnota
                rozpis.add("${kr.popis}: +$hodnota PB")
            }
        }

        if (zakladniSoucetPb <= 0) return nulove

        if (nasobekPulDruhehoStoASedma) {
            zakladniSoucetPb = ((zakladniSoucetPb * 3) + 1) / 2
            rozpis.add("Sto a Sedma na ≤4 trumfy: 1,5× PB")
        }

        if (trumf == BarvaKarty.CERVENE) {
            zakladniSoucetPb *= 2
            rozpis.add("Červené trumfy: 2× PB")
        }

        bodyPb[fh] = zakladniSoucetPb
        return VysledekPremiovychBodu(bodyPb, rozpis)
    }

    /**
     * Převod jednotek sazeb (kde 1 jednotka = základní Hra = 0,20 Kč v tabulce ČSM) na celé Ziskové body (ZB) v Kč,
     * aby přesně odpovídaly měřítku Bodovací tabulky PB (0,20 Kč základ -> Hra od 2 obránců = 0,4 Kč, Sto = 1,6 Kč, Betl = 6 Kč, Durch = 12 Kč, 2×7 = 16 Kč).
     */
    fun jednotkyNaZiskoveBodyCsm(jednotkyCelkem: Int): Int {
        return (jednotkyCelkem * 0.2).roundToInt()
    }

    fun vyhodnotMariaseSvazove(stav: StavMarias): VyuctovaniMariase {
        val fh = stav.indexForhonta
        val forhontJmeno = stav.jmenaHracu.getOrElse(fh) { "Forhont" }
        val cerveneNasobek = if (!stav.jeBetlNeboDurch && stav.trumf == BarvaKarty.CERVENE) 2 else 1
        val polozky = ArrayList<PolozkaVyuctovaniMariase>()

        val bodyTalonu = stav.talon.sumOf { it.hodnota.bodyMariasSedma }
        val kartyF = stav.bodyKaretForhont
        val kartyO = stav.bodyKaretObrana + bodyTalonu
        val hlaskyF = stav.hlaskyForhont
        val hlaskyO = stav.hlaskyObrana
        val celkemF = kartyF + hlaskyF
        val celkemO = kartyO + hlaskyO

        val jednaHlaskaSta = jedinaHlaskaDoZakladuSta(
            rezimMariase = stav.rezimMariase,
            trumf = stav.trumf,
            hlaskyForhontCelkem = hlaskyF,
            nahlasenaMaskaForhont = stav.nahlaseneHlaskyMaska.getOrElse(fh) { 0 },
            prvniHlaskaForhonta = stav.prvniHlaskaForhonta
        )
        val ctyriPomocneProti = maObranceCtyriAPomocne(stav.ruceObranyNaZacatku, stav.pomocnaBarva)

        val jednotkyNaObrance = spoctiJednotkyForhontaSvazove(
            rezimMariase = stav.rezimMariase,
            zavazek = stav.zavazek,
            trumf = stav.trumf,
            nasobekFlekHra = stav.nasobekFlekHra,
            nasobekFlekSedma = stav.nasobekFlekSedma,
            bodyKaretForhont = kartyF,
            bodyKaretObrana = stav.bodyKaretObrana,
            bodyTalonu = bodyTalonu,
            hlaskyForhont = hlaskyF,
            hlaskyObrana = hlaskyO,
            jednaHlaskaDoZakladuSta = jednaHlaskaSta,
            stav9Sedma = stav.stavDevatehoStychuSedma,
            stav10Sedma = stav.stavPoslednihoStychuSedma,
            pocetStychuForhont = stav.pocetStychuForhont,
            pocetStychuObrana = stav.pocetStychuObrana,
            ctyriPomocneProti = ctyriPomocneProti
        )

        if (stav.zavazek == ZavazekMariase.BETL) {
            val uhral = stav.pocetStychuForhont == 0
            polozky.add(
                PolozkaVyuctovaniMariase(
                    popis = "Závazek Betl (koef. 15 • ${stav.nasobekFlekHra}×)",
                    hodnotaText = if (uhral) "Uhráno (0 zdvihů)" else "Padl (${sklonujStychyMariase(stav.pocetStychuForhont)})",
                    jeZvyraznena = true
                )
            )
        } else if (stav.zavazek == ZavazekMariase.DURCH) {
            val uhral = stav.pocetStychuObrana == 0
            polozky.add(
                PolozkaVyuctovaniMariase(
                    popis = "Závazek Durch (koef. 30 • ${stav.nasobekFlekHra}×)",
                    hodnotaText = if (uhral) "Uhráno (všech 10 zdvihů)" else "Padl (obrana vzala zdvih)",
                    jeZvyraznena = true
                )
            )
        } else {
            polozky.add(
                PolozkaVyuctovaniMariase(
                    popis = "Aktér ($forhontJmeno)",
                    hodnotaText = "$celkemF b. (${kartyF}+hl. $hlaskyF • ${sklonujStychyMariase(stav.pocetStychuForhont)})",
                    jeZvyraznena = celkemF > celkemO
                )
            )
            polozky.add(
                PolozkaVyuctovaniMariase(
                    popis = "Obrana",
                    hodnotaText = "$celkemO b. (${kartyO}+hl. $hlaskyO • ${sklonujStychyMariase(stav.pocetStychuObrana)})",
                    jeZvyraznena = celkemO > celkemF
                )
            )

            val trumfPopis = buildString {
                append(stav.trumf?.ceskyNazev ?: "—")
                if (cerveneNasobek == 2) append(" (2×)")
                if (stav.zavazek.hlasiDveSedmy && stav.pomocnaBarva != null) {
                    append(" • pom. ${stav.pomocnaBarva.ceskyNazev}")
                }
                if (stav.volenoZTalonu) append(" • náhradní volba")
            }
            polozky.add(
                PolozkaVyuctovaniMariase(
                    popis = "Trumfy",
                    hodnotaText = trumfPopis,
                    jeZvyraznena = cerveneNasobek == 2
                )
            )

            if (stav.zavazek.hlasiSto) {
                val zakladF = kartyF + jednaHlaskaSta
                val uhralSto = zakladF >= 100
                val popisSto = if (uhralSto) {
                    val nadSto = (celkemF - 100) / 10
                    if (nadSto > 0) "Uhráno ($celkemF b. • +${nadSto * 10} nad sto)" else "Uhráno ($ zakladF/$celkemF b.)".replace("$ ", "")
                } else {
                    val chybi = ((100 - zakladF) / 10) * 10
                    "Padlo (základ s 1 hl.: $zakladF b. • chybí $chybi b.)"
                }
                polozky.add(
                    PolozkaVyuctovaniMariase(
                        popis = "Hlášené Sto (koef. 4 • ${stav.nasobekFlekHra}×)",
                        hodnotaText = popisSto,
                        jeZvyraznena = true
                    )
                )
            } else if (!stav.zavazek.hlasiDveSedmy) {
                val vyhraHry = celkemF > celkemO
                if (vyhraHry && celkemF >= 100) {
                    polozky.add(
                        PolozkaVyuctovaniMariase(
                            popis = "Tiché sto aktéra ($celkemF b.)",
                            hodnotaText = "2× sazba hry (+ za desítky nad 100)",
                            jeZvyraznena = true
                        )
                    )
                } else if (!vyhraHry && celkemO >= 100) {
                    polozky.add(
                        PolozkaVyuctovaniMariase(
                            popis = "Tiché sto obrany ($celkemO b.)",
                            hodnotaText = "2× sazba hry (+ za desítky nad 100)",
                            jeZvyraznena = true
                        )
                    )
                } else {
                    polozky.add(
                        PolozkaVyuctovaniMariase(
                            popis = "Hra (koef. 1 • ${stav.nasobekFlekHra}×)",
                            hodnotaText = if (vyhraHry) "Uhráno na body" else "Obrana ubránila",
                            jeZvyraznena = false
                        )
                    )
                }
            }

            if (stav.zavazek.hlasiDveSedmy) {
                val uhralObe = !ctyriPomocneProti && stav.stavDevatehoStychuSedma == 1 && stav.stavPoslednihoStychuSedma == 1
                val duvod = when {
                    ctyriPomocneProti -> "Neuhráno (4+ pomocné v jedné ruce obrany)"
                    uhralObe -> "Obě sedmy uhrány (9. i 10. zdvih)!"
                    else -> "Neuhráno"
                }
                polozky.add(
                    PolozkaVyuctovaniMariase(
                        popis = "Dvě sedmy (koef. 40 • ${stav.nasobekFlekSedma}×)",
                        hodnotaText = duvod,
                        jeZvyraznena = true
                    )
                )
            } else if (stav.zavazek.hlasiSedmu) {
                val uhral7 = stav.stavPoslednihoStychuSedma == 1
                polozky.add(
                    PolozkaVyuctovaniMariase(
                        popis = "Hlášená Sedma (koef. 2 • ${stav.nasobekFlekSedma}×)",
                        hodnotaText = if (uhral7) "Uhráno v 10. zdvihu" else "Neuhráno / zabita",
                        jeZvyraznena = true
                    )
                )
            } else {
                when (stav.stavPoslednihoStychuSedma) {
                    1 -> polozky.add(PolozkaVyuctovaniMariase("Tichá sedma aktéra (koef. 1)", "Uhrána v 10. zdvihu", true))
                    -1 -> polozky.add(PolozkaVyuctovaniMariase("Zabitá tichá sedma aktéra", "Přebita v 10. zdvihu", true))
                    2 -> polozky.add(PolozkaVyuctovaniMariase("Tichá sedma obrany (koef. 1)", "Uhrána v 10. zdvihu", true))
                    -2 -> polozky.add(PolozkaVyuctovaniMariase("Zabitá tichá sedma obrany", "Aktér zabil v 10. zdvihu", true))
                }
            }
        }

        val naObranceTereziany = jednotkyNaObrance * 10
        val ziskForhontaTereziany = naObranceTereziany * 2
        val ziskObranceTereziany = -naObranceTereziany

        // Svazové Ziskové body (ZB), Prémiové body (PB) a Soutěžní/Součtové body (SB = ZB + PB)
        val premiove = spoctiPremioveBody(stav)
        val zbForhont = jednotkyNaZiskoveBodyCsm(jednotkyNaObrance * 2)
        val zbObrance = jednotkyNaZiskoveBodyCsm(-jednotkyNaObrance)

        polozky.add(
            PolozkaVyuctovaniMariase(
                popis = "Sazba na obránce (ZB)",
                hodnotaText = "${abs(naObranceTereziany)} tereziánů (aktér ${if (ziskForhontaTereziany >= 0) "+" else ""}$ziskForhontaTereziany)",
                jeZvyraznena = true
            )
        )

        val celkemUdelenoPb = premiove.bodyHracuPb.sum()
        if (celkemUdelenoPb > 0) {
            polozky.add(
                PolozkaVyuctovaniMariase(
                    popis = "Prémiové body ČSM (PB)",
                    hodnotaText = premiove.rozpisPolozek.joinToString(" • "),
                    jeZvyraznena = true
                )
            )
        }

        val souhrnSb = (0..2).joinToString(" • ") { idx ->
            val jm = stav.jmenaHracu.getOrElse(idx) { "H${idx + 1}" }
            val zb = if (idx == fh) zbForhont else zbObrance
            val pb = premiove.bodyHracuPb.getOrElse(idx) { 0 }
            val sb = zb + pb
            val zn = if (sb >= 0) "+" else ""
            "$jm: ${zn}$sb SB (${if (zb >= 0) "+" else ""}$zb ZB + $pb PB)"
        }
        polozky.add(
            PolozkaVyuctovaniMariase(
                popis = "Součtové body ČSM (SB)",
                hodnotaText = souhrnSb,
                jeZvyraznena = true
            )
        )

        val nadpis = when {
            ziskForhontaTereziany > 0 -> "Aktér $forhontJmeno vyhrává!"
            ziskForhontaTereziany < 0 -> "Obrana porazila aktéra!"
            else -> "Smír u stolu!"
        }

        val hraci = List(3) { idx ->
            val jeFh = idx == fh
            val zmenaTerezianu = if (jeFh) ziskForhontaTereziany else ziskObranceTereziany
            val pbHrace = premiove.bodyHracuPb.getOrElse(idx) { 0 }
            // V měřítku tereziánů (základ Hry = 10 tereziánů oproti 0,20 Kč = 50×) je 1 PB = 50 zápasových bodů,
            // takže bodyZapasu přesně drží oficiální svazový poměr SB = ZB + PB, zatímco zmenaTerezianu vyplácí čisté ZB!
            val zapasoveSb = zmenaTerezianu + pbHrace * 50
            HracVyuctovaniMariase(
                indexHrace = idx,
                jmenoHrace = stav.jmenaHracu.getOrElse(idx) { "Hráč ${idx + 1}" },
                jeVitez = if (zapasoveSb != 0) zapasoveSb > 0 else zmenaTerezianu > 0,
                bodyZapasu = zapasoveSb,
                zmenaTerezianu = zmenaTerezianu
            )
        }

        return VyuctovaniMariase(
            nadpis = nadpis,
            podnadpis = "${stav.rezimMariase.plnyNazev} (${stav.zavazek.nazev}) • Svazová pravidla ČSM",
            polozky = polozky,
            hraci = hraci
        )
    }
}
