package cz.mares.ceskekarty

import kotlin.math.max
import kotlin.random.Random
import kotlinx.coroutines.delay

const val FIREBASE_DB_ZAKLAD = "https://mares-games-default-rtdb.europe-west1.firebasedatabase.app"
const val CLOUDFLARE_WORKER_URL = "https://ceske-karty.drozkar.workers.dev"
private const val ZEBRICEK_GAME_ID = "ceske_karty"

const val LIMIT_ZELENA_MS = 10_000L
const val LIMIT_ODPOJENI_MS = 60_000L

enum class StavPripojeniHrace {
    ONLINE_ZELENA,
    VYPADEK_ZLUTA,
    ODPOJEN_CERVENA
}

data class InfoPripojeniHrace(
    val stav: StavPripojeniHrace,
    val zbyvaSekundDoUkonceni: Int
)

data class TepHrace(
    val deviceId: String,
    val casMs: Long
)

data class HracUStolu(
    val deviceId: String,
    val prezdivka: String,
    val tereziany: Int
)

enum class StavMistnosti {
    CEKANI,
    HRAJE_SE,
    DOHRANO,
    UKONCENO_VYPADKEM
}

data class OnlineStul(
    val roomId: String,
    val nazevStolu: String,
    val typHry: TypHry,
    val maxHracu: Int,
    val pinKod: String,
    val hostDeviceId: String,
    val stavMistnosti: StavMistnosti,
    val hraci: List<HracUStolu>,
    val serializovanyStavHry: String,
    val verzeStavu: Int,
    val zacatekTahuMs: Long,
    val vytvorenoMs: Long,
    val ukoncenoKym: String,
    val turnajId: String,
    val slotZapasu: Int,
    val cisloRozdani: Int,
    val celkemRozdani: Int,
    val soucetBoduHracu: List<Int>,
    val tepyHracu: List<TepHrace>,
    val variantaPravidel: VariantaPravidel = VariantaPravidel.HOSPODSKA,
    val rezimMariase: RezimMariase = RezimMariase.VOLENY
) {
    val jeSoukromy: Boolean
        get() = pinKod.isNotEmpty()

    fun indexLokalnihoHrace(mojeDeviceId: String): Int {
        return hraci.indexOfFirst { it.deviceId == mojeDeviceId }
    }

    fun infoPripojeni(deviceId: String, nyniMs: Long): InfoPripojeniHrace {
        if (jeBotDeviceId(deviceId)) {
            return InfoPripojeniHrace(
                stav = StavPripojeniHrace.ONLINE_ZELENA,
                zbyvaSekundDoUkonceni = 60
            )
        }
        val zaznam = tepyHracu.firstOrNull { it.deviceId == deviceId }
        val posledniMs = zaznam?.casMs ?: vytvorenoMs
        val prodleva = max(0L, nyniMs - posledniMs)
        val zbyvaSekund = max(0L, (LIMIT_ODPOJENI_MS - prodleva + 999L) / 1000L).toInt()
        val stav = when {
            prodleva <= LIMIT_ZELENA_MS -> StavPripojeniHrace.ONLINE_ZELENA
            prodleva < LIMIT_ODPOJENI_MS -> StavPripojeniHrace.VYPADEK_ZLUTA
            else -> StavPripojeniHrace.ODPOJEN_CERVENA
        }
        return InfoPripojeniHrace(stav = stav, zbyvaSekundDoUkonceni = zbyvaSekund)
    }
}

data class ZaznamZebricku(
    val poradi: Int,
    val prezdivka: String,
    val tereziany: Int,
    val jeLokalniHrac: Boolean
)

sealed class VysledekRegistraceNicku {
    data class Uspech(val zprava: String = "") : VysledekRegistraceNicku()
    data class Chyba(val zprava: String) : VysledekRegistraceNicku()
}

sealed class JsonPrvek {
    data class Objekt(val polozky: List<Pair<String, JsonPrvek>>) : JsonPrvek() {
        fun pole(klic: String): JsonPrvek? = polozky.firstOrNull { it.first == klic }?.second
        fun retezec(klic: String, vychozi: String = ""): String =
            (pole(klic) as? Retezec)?.hodnota ?: vychozi
        fun cisloLong(klic: String, vychozi: Long = 0L): Long =
            (pole(klic) as? Cislo)?.hodnota?.toLong() ?: vychozi
        fun cisloInt(klic: String, vychozi: Int = 0): Int =
            (pole(klic) as? Cislo)?.hodnota?.toInt() ?: vychozi
    }

    data class Pole(val prvky: List<JsonPrvek>) : JsonPrvek()
    data class Retezec(val hodnota: String) : JsonPrvek()
    data class Cislo(val hodnota: Double) : JsonPrvek()
    data class Logicka(val hodnota: Boolean) : JsonPrvek()
    data object Prazdno : JsonPrvek()
}

private class JsonCtecka(private val zdroj: String) {
    private var pozice = 0

    fun parsuj(): JsonPrvek {
        preskocBileZnaky()
        if (pozice >= zdroj.length) return JsonPrvek.Prazdno
        return parsujHodnotu()
    }

    private fun preskocBileZnaky() {
        while (pozice < zdroj.length && zdroj[pozice].isWhitespace()) {
            pozice++
        }
    }

    private fun parsujHodnotu(): JsonPrvek {
        preskocBileZnaky()
        if (pozice >= zdroj.length) return JsonPrvek.Prazdno
        return when (zdroj[pozice]) {
            '{' -> parsujObjekt()
            '[' -> parsujPole()
            '"' -> JsonPrvek.Retezec(parsujRetezec())
            't', 'f' -> parsujBool()
            'n' -> parsujNull()
            else -> parsujCislo()
        }
    }

    private fun parsujObjekt(): JsonPrvek.Objekt {
        pozice++
        val seznam = ArrayList<Pair<String, JsonPrvek>>()
        preskocBileZnaky()
        if (pozice < zdroj.length && zdroj[pozice] == '}') {
            pozice++
            return JsonPrvek.Objekt(seznam)
        }
        while (pozice < zdroj.length) {
            preskocBileZnaky()
            if (pozice >= zdroj.length || zdroj[pozice] != '"') break
            val klic = parsujRetezec()
            preskocBileZnaky()
            if (pozice < zdroj.length && zdroj[pozice] == ':') pozice++
            val hodnota = parsujHodnotu()
            seznam.add(klic to hodnota)
            preskocBileZnaky()
            if (pozice < zdroj.length && zdroj[pozice] == ',') {
                pozice++
            } else if (pozice < zdroj.length && zdroj[pozice] == '}') {
                pozice++
                break
            } else {
                break
            }
        }
        return JsonPrvek.Objekt(seznam)
    }

    private fun parsujPole(): JsonPrvek.Pole {
        pozice++
        val seznam = ArrayList<JsonPrvek>()
        preskocBileZnaky()
        if (pozice < zdroj.length && zdroj[pozice] == ']') {
            pozice++
            return JsonPrvek.Pole(seznam)
        }
        while (pozice < zdroj.length) {
            seznam.add(parsujHodnotu())
            preskocBileZnaky()
            if (pozice < zdroj.length && zdroj[pozice] == ',') {
                pozice++
            } else if (pozice < zdroj.length && zdroj[pozice] == ']') {
                pozice++
                break
            } else {
                break
            }
        }
        return JsonPrvek.Pole(seznam)
    }

    private fun parsujRetezec(): String {
        if (pozice >= zdroj.length || zdroj[pozice] != '"') return ""
        pozice++
        val sb = StringBuilder()
        while (pozice < zdroj.length) {
            val c = zdroj[pozice++]
            if (c == '"') break
            if (c == '\\' && pozice < zdroj.length) {
                when (val esc = zdroj[pozice++]) {
                    '"' -> sb.append('"')
                    '\\' -> sb.append('\\')
                    '/' -> sb.append('/')
                    'b' -> sb.append('\b')
                    'f' -> sb.append('\u000C')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    'u' -> {
                        if (pozice + 4 <= zdroj.length) {
                            val hex = zdroj.substring(pozice, pozice + 4)
                            val kod = hex.toIntOrNull(16)
                            if (kod != null) sb.append(kod.toChar())
                            pozice += 4
                        }
                    }
                    else -> sb.append(esc)
                }
            } else {
                sb.append(c)
            }
        }
        return sb.toString()
    }

    private fun parsujBool(): JsonPrvek {
        return if (zdroj.startsWith("true", pozice)) {
            pozice += 4
            JsonPrvek.Logicka(true)
        } else if (zdroj.startsWith("false", pozice)) {
            pozice += 5
            JsonPrvek.Logicka(false)
        } else {
            pozice++
            JsonPrvek.Prazdno
        }
    }

    private fun parsujNull(): JsonPrvek {
        if (zdroj.startsWith("null", pozice)) {
            pozice += 4
        } else {
            pozice++
        }
        return JsonPrvek.Prazdno
    }

    private fun parsujCislo(): JsonPrvek {
        val start = pozice
        while (pozice < zdroj.length && zdroj[pozice] in "0123456789+-eE.") {
            pozice++
        }
        val vyrez = zdroj.substring(start, pozice)
        val d = vyrez.toDoubleOrNull()
        return if (d != null) JsonPrvek.Cislo(d) else JsonPrvek.Prazdno
    }
}

fun parsujJsonText(text: String): JsonPrvek = JsonCtecka(text).parsuj()

fun jsonEscape(text: String): String {
    val sb = StringBuilder(text.length + 8)
    sb.append('"')
    for (c in text) {
        when (c) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            else -> {
                if (c.code < 32) {
                    val hex = c.code.toString(16).padStart(4, '0')
                    sb.append("\\u").append(hex)
                } else {
                    sb.append(c)
                }
            }
        }
    }
    sb.append('"')
    return sb.toString()
}

fun urlKodujKomponentu(text: String): String {
    val povolene = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-_.~"
    val bajty = text.encodeToByteArray()
    val sb = StringBuilder(bajty.size * 2)
    for (b in bajty) {
        val neznam = b.toInt() and 0xFF
        val znak = neznam.toChar()
        if (znak in povolene) {
            sb.append(znak)
        } else {
            val hex = neznam.toString(16).uppercase().padStart(2, '0')
            sb.append('%').append(hex)
        }
    }
    return sb.toString()
}

object OnlineManager {

    private var posunCasuServeruMs: Long = 0L
    private var posledniSynchronizaceCasuMs: Long = 0L
    private val znamePinyStolu = HashMap<String, String>()

    fun zapamatujPinStolu(roomId: String, cistyPin: String) {
        val pin = cistyPin.trim()
        if (roomId.isNotBlank() && pin.isNotEmpty()) {
            znamePinyStolu[roomId] = pin
        } else if (roomId.isNotBlank()) {
            znamePinyStolu.remove(roomId)
        }
    }

    fun ziskejZnamyPinStolu(roomId: String): String {
        return znamePinyStolu[roomId].orEmpty()
    }

    private fun vypoctiOtiskPinuStolu(roomId: String, cistyPin: String): String {
        val pin = cistyPin.trim()
        if (pin.isEmpty()) return ""
        return "h:" + vypoctiSha256Hex("ck_room_pin_v1:$roomId:$pin").take(24)
    }

    private fun overPinSoukromehoStolu(roomId: String, ulozenyPin: String, zadanyPin: String): Boolean {
        if (ulozenyPin.isEmpty()) return true
        val cistyZadany = zadanyPin.trim()
        if (cistyZadany.isEmpty()) return false
        return if (ulozenyPin.startsWith("h:")) {
            ulozenyPin == vypoctiOtiskPinuStolu(roomId, cistyZadany)
        } else {
            ulozenyPin == cistyZadany
        }
    }

    private fun zakodujBase64Bajty(data: ByteArray): String {
        if (data.isEmpty()) return ""
        val abeceda = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val sb = StringBuilder(((data.size + 2) / 3) * 4)
        var i = 0
        while (i < data.size) {
            val b0 = data[i].toInt() and 0xFF
            val b1 = if (i + 1 < data.size) data[i + 1].toInt() and 0xFF else 0
            val b2 = if (i + 2 < data.size) data[i + 2].toInt() and 0xFF else 0
            val zb = data.size - i
            val trojice = (b0 shl 16) or (b1 shl 8) or b2
            sb.append(abeceda[(trojice ushr 18) and 0x3F])
            sb.append(abeceda[(trojice ushr 12) and 0x3F])
            sb.append(if (zb >= 2) abeceda[(trojice ushr 6) and 0x3F] else '=')
            sb.append(if (zb >= 3) abeceda[trojice and 0x3F] else '=')
            i += 3
        }
        return sb.toString()
    }

    private fun odvodKlicStoluBajty(roomId: String): ByteArray {
        val hex = vypoctiSha256Hex("ck_room_state_v1:$roomId")
        val klic = ByteArray(32)
        for (i in 0 until 32) {
            val hi = hex[i * 2].digitToIntOrNull(16) ?: 0
            val lo = hex[i * 2 + 1].digitToIntOrNull(16) ?: 0
            klic[i] = ((hi shl 4) or lo).toByte()
        }
        return klic
    }

    internal fun zakodujStavProServer(roomId: String, cistyStav: String): String {
        if (cistyStav.isEmpty()) return ""
        if (cistyStav.startsWith("enc1:")) return cistyStav
        val klic = odvodKlicStoluBajty(roomId)
        val zdroj = cistyStav.encodeToByteArray()
        val maskovano = ByteArray(zdroj.size)
        for (i in zdroj.indices) {
            maskovano[i] = (zdroj[i].toInt() xor klic[i % klic.size].toInt()).toByte()
        }
        return "enc1:" + zakodujBase64Bajty(maskovano)
    }

    internal fun dekodujStavZeServeru(roomId: String, surovyStav: String): String {
        if (surovyStav.isEmpty() || !surovyStav.startsWith("enc1:")) return surovyStav
        return runCatching {
            val b64 = surovyStav.removePrefix("enc1:")
            val maskovano = dekodujBase64Bloky(arrayOf(b64))
            val klic = odvodKlicStoluBajty(roomId)
            val ciste = ByteArray(maskovano.size)
            for (i in maskovano.indices) {
                ciste[i] = (maskovano[i].toInt() xor klic[i % klic.size].toInt()).toByte()
            }
            ciste.decodeToString()
        }.getOrDefault(surovyStav)
    }

    private fun klicUctuProNick(prezdivka: String): String {
        return urlKodujKomponentu(prezdivka.trim().lowercase())
    }

    internal suspend fun dotazSOpakovanim(
        metoda: String,
        url: String,
        jsonTelo: String? = null,
        pokusy: Int = 3
    ): SitovaOdpoved {
        var posledni = SitovaOdpoved(0, "", false)
        for (pokus in 0 until pokusy) {
            posledni = provedSitovyDotaz(metoda, url, jsonTelo)
            if (posledni.uspesne) return posledni
            if (posledni.stavovyKod == 401 || posledni.stavovyKod == 403) {
                return posledni
            }
            if (pokus < pokusy - 1) {
                delay(350L * (pokus + 1))
            }
        }
        return posledni
    }

    suspend fun ziskejOverenyCasServeruMs(vynutitObnoveni: Boolean = false): Long {
        val lokalniNyni = ziskejAktualniCasMs()
        if (!vynutitObnoveni && posledniSynchronizaceCasuMs > 0L && lokalniNyni - posledniSynchronizaceCasuMs < 180_000L) {
            return lokalniNyni + posunCasuServeruMs
        }
        val odpoved = provedSitovyDotaz("GET", "$CLOUDFLARE_WORKER_URL/time")
        if (odpoved.uspesne && odpoved.telo.isNotBlank()) {
            val obj = parsujJsonText(odpoved.telo) as? JsonPrvek.Objekt
            val serverMs = obj?.cisloLong("nowMs", 0L) ?: 0L
            if (serverMs > 1_700_000_000_000L) {
                val poDotazu = ziskejAktualniCasMs()
                posunCasuServeruMs = serverMs - poDotazu
                posledniSynchronizaceCasuMs = poDotazu
                return serverMs
            }
        }
        return lokalniNyni + posunCasuServeruMs
    }

    fun odhadniAktualniServerovyCasMs(): Long {
        return ziskejAktualniCasMs() + posunCasuServeruMs
    }

    suspend fun overAUlozPrezdivku(kandidat: String, pin: String = ""): VysledekRegistraceNicku {
        val cista = kandidat.trim()
            .replace("/", "")
            .replace(".", "")
            .replace("#", "")
            .replace("$", "")
            .replace("[", "")
            .replace("]", "")

        if (cista.length < 3) {
            return VysledekRegistraceNicku.Chyba("Přezdívka musí mít alespoň 3 znaky.")
        }
        if (cista.length > 18) {
            return VysledekRegistraceNicku.Chyba("Přezdívka může mít nejvýše 18 znaků.")
        }

        val cistyPin = pin.trim()
        if (cistyPin.length != 4 || !cistyPin.all { it.isDigit() }) {
            return VysledekRegistraceNicku.Chyba("Zadej prosím 4 číslice PIN kódu.")
        }

        uzavriNeukoncenouKauciPoStartu()
        ziskejOverenyCasServeruMs()
        val dnes = aktualniCisloDne()
        val zadanyOtisk = vypoctiOtiskPinu(cista, cistyPin)
        val mojeId = ziskejUnikatniIdZarizeni()
        val klicUctu = klicUctuProNick(cista)
        val urlUcet = "$FIREBASE_DB_ZAKLAD/card_accounts/$klicUctu.json"

        val odpovedUcet = dotazSOpakovanim("GET", urlUcet, pokusy = 2)
        if (!odpovedUcet.uspesne) {
            return if (odpovedUcet.stavovyKod == 401 || odpovedUcet.stavovyKod == 403) {
                VysledekRegistraceNicku.Chyba("Přístup k účtům je zamítnut (aktualizuj prosím Rules ve Firebase).")
            } else {
                VysledekRegistraceNicku.Chyba("Nelze se spojit se serverem — zkontroluj připojení k internetu.")
            }
        }

        val ucetObj = if (odpovedUcet.telo.isNotBlank() && odpovedUcet.telo.trim() != "null") {
            parsujJsonText(odpovedUcet.telo) as? JsonPrvek.Objekt
        } else null

        if (ucetObj != null) {
            val ulozenyOtisk = ucetObj.retezec("pinHash", "")
            val kanonickyNick = ucetObj.retezec("nick", cista).ifBlank { cista }
            if (ulozenyOtisk.isNotEmpty() && ulozenyOtisk != zadanyOtisk) {
                return VysledekRegistraceNicku.Chyba("Přezdívka $kanonickyNick již existuje — zadaný PIN nesouhlasí.")
            }

            val urlHs = "$FIREBASE_DB_ZAKLAD/high_scores/$ZEBRICEK_GAME_ID/${urlKodujKomponentu(kanonickyNick)}.json"
            val odpovedHs = dotazSOpakovanim("GET", urlHs, pokusy = 2)
            val hsObj = if (odpovedHs.uspesne && odpovedHs.telo.isNotBlank() && odpovedHs.telo.trim() != "null") {
                parsujJsonText(odpovedHs.telo) as? JsonPrvek.Objekt
            } else null

            val puvodniDeviceId = ucetObj.retezec("deviceId", "").ifEmpty {
                hsObj?.retezec("deviceId", "")?.ifEmpty { mojeId } ?: mojeId
            }
            val stejnyLokalniUcet = nactiUlozenouPrezdivku().equals(kanonickyNick, ignoreCase = true)
            val ucetTereziany = ucetObj.cisloInt("score", -1)
            val hsTereziany = hsObj?.cisloInt("score", -1) ?: -1
            val serverTereziany = when {
                ucetTereziany >= 0 -> ucetTereziany
                hsTereziany >= 0 -> hsTereziany
                else -> STARTOVNI_TEREZIANY
            }.coerceIn(0, 999_999)

            val obnoveneTereziany = if (stejnyLokalniUcet && puvodniDeviceId == mojeId) {
                nactiLokalniTereziany()
            } else {
                serverTereziany
            }

            val surovyUcetDen = ucetObj.cisloInt("lastDailyDay", 0)
            val cistyUcetDen = if (surovyUcetDen > dnes + 1) 0 else surovyUcetDen.coerceAtLeast(0)
            val lokalniDen = nactiPosledniDenOdmeny().let { if (it > dnes + 1) 0 else it }
            val posledniDen = if (stejnyLokalniUcet) max(cistyUcetDen, lokalniDen) else cistyUcetDen

            val surovyPodporaDen = ucetObj.cisloInt("lastSupportDay", 0)
            val cistyPodporaDen = if (surovyPodporaDen > dnes + 1) 0 else surovyPodporaDen.coerceAtLeast(0)
            val lokalniPodporaDen = nactiPosledniDenPodpory().let { if (it > dnes + 1) 0 else it }
            val posledniPodpora = if (stejnyLokalniUcet) max(cistyPodporaDen, lokalniPodporaDen) else cistyPodporaDen
            val nyni = odhadniAktualniServerovyCasMs()

            val teloUcet = """{"nick":${jsonEscape(kanonickyNick)},"pinHash":${jsonEscape(zadanyOtisk)},"deviceId":${jsonEscape(puvodniDeviceId)},"score":$obnoveneTereziany,"lastDailyDay":$posledniDen,"lastSupportDay":$posledniPodpora,"updatedAt":$nyni}"""
            val zapisUcet = dotazSOpakovanim("PUT", urlUcet, teloUcet, pokusy = 2)
            if (!zapisUcet.uspesne) {
                return VysledekRegistraceNicku.Chyba("Nepodařilo se potvrdit obnovu účtu v databázi (kód ${zapisUcet.stavovyKod}).")
            }

            val teloHs = """{"score":$obnoveneTereziany,"deviceId":${jsonEscape(puvodniDeviceId)},"updatedAt":$nyni}"""
            dotazSOpakovanim("PUT", urlHs, teloHs, pokusy = 2)

            if (!stejnyLokalniUcet) {
                vymazAktivniKauciHry()
                vymazHistoriiVyplacenychRozdani()
            }
            ulozObnoveneIdZarizeni(puvodniDeviceId)
            ulozPrezdivkuTrvale(kanonickyNick)
            ulozPinOtiskTrvale(zadanyOtisk)
            ulozLokalniTereziany(obnoveneTereziany)
            ulozPosledniDenOdmeny(posledniDen)
            ulozPosledniDenPodpory(posledniPodpora)

            return VysledekRegistraceNicku.Uspech(
                "Účet $kanonickyNick (${formatujTereziany(obnoveneTereziany)}) byl úspěšně obnoven!"
            )
        }

        val urlHs = "$FIREBASE_DB_ZAKLAD/high_scores/$ZEBRICEK_GAME_ID/${urlKodujKomponentu(cista)}.json"
        val odpovedHs = dotazSOpakovanim("GET", urlHs, pokusy = 2)
        val hsPrvek = if (odpovedHs.uspesne && odpovedHs.telo.isNotBlank() && odpovedHs.telo.trim() != "null") {
            parsujJsonText(odpovedHs.telo)
        } else JsonPrvek.Prazdno

        val hsSkore = when (hsPrvek) {
            is JsonPrvek.Objekt -> hsPrvek.cisloInt("score", -1)
            is JsonPrvek.Cislo -> hsPrvek.hodnota.toInt()
            else -> -1
        }
        val hsDeviceId = (hsPrvek as? JsonPrvek.Objekt)?.retezec("deviceId", "") ?: ""
        if (hsPrvek is JsonPrvek.Objekt || hsPrvek is JsonPrvek.Cislo) {
            if (hsDeviceId.isNotEmpty() && hsDeviceId != mojeId) {
                return VysledekRegistraceNicku.Chyba("Tato přezdívka je již obsazena jiným hráčem.")
            }
            if (hsPrvek is JsonPrvek.Cislo) {
                return VysledekRegistraceNicku.Chyba("Tato přezdívka je již obsazena v žebříčku.")
            }
        }

        val startTereziany = (if (hsSkore >= 0) hsSkore else STARTOVNI_TEREZIANY).coerceIn(0, 999_999)
        val lokalniDen = nactiPosledniDenOdmeny().let { if (it > dnes + 1) 0 else it }
        val posledniDen = if (hsSkore >= 0) lokalniDen else dnes
        val posledniPodpora = nactiPosledniDenPodpory().let { if (it > dnes + 1) 0 else it }
        val nyni = odhadniAktualniServerovyCasMs()
        val teloUcet = """{"nick":${jsonEscape(cista)},"pinHash":${jsonEscape(zadanyOtisk)},"deviceId":${jsonEscape(mojeId)},"score":$startTereziany,"lastDailyDay":$posledniDen,"lastSupportDay":$posledniPodpora,"updatedAt":$nyni}"""
        val zapisUcet = dotazSOpakovanim("PUT", urlUcet, teloUcet, pokusy = 2)
        if (!zapisUcet.uspesne) {
            return if (zapisUcet.stavovyKod == 401 || zapisUcet.stavovyKod == 403) {
                VysledekRegistraceNicku.Chyba("Zápis účtu byl zamítnut databází — ulož prosím nové Rules ve Firebase.")
            } else {
                VysledekRegistraceNicku.Chyba("Nepodařilo se uložit účet na server — zkontroluj připojení.")
            }
        }

        val teloHs = """{"score":$startTereziany,"deviceId":${jsonEscape(mojeId)},"updatedAt":$nyni}"""
        dotazSOpakovanim("PUT", urlHs, teloHs, pokusy = 2)

        ulozPrezdivkuTrvale(cista)
        ulozPinOtiskTrvale(zadanyOtisk)
        ulozLokalniTereziany(startTereziany)
        ulozPosledniDenOdmeny(posledniDen)
        ulozPosledniDenPodpory(posledniPodpora)

        return VysledekRegistraceNicku.Uspech(
            "Účet $cista uložen — do začátku máš ${formatujTereziany(startTereziany)}!"
        )
    }

    suspend fun doplnPinKeStavajiciPrezdivce(pin: String): VysledekRegistraceNicku {
        val aktualniNick = nactiUlozenouPrezdivku()
        if (aktualniNick.isEmpty()) {
            return VysledekRegistraceNicku.Chyba("Nejprve si zvol přezdívku.")
        }
        return overAUlozPrezdivku(aktualniNick, pin)
    }

    suspend fun smazAktualniUcet(): Result<String> {
        val nick = nactiUlozenouPrezdivku().trim()
        if (nick.isEmpty()) {
            return Result.failure(Exception("Žádný účet není momentálně přihlášen."))
        }

        val pinOtisk = nactiUlozenyPinOtisk()
        val mojeId = ziskejUnikatniIdZarizeni()
        val klicUctu = klicUctuProNick(nick)
        val urlUcet = "$FIREBASE_DB_ZAKLAD/card_accounts/$klicUctu.json"

        val kontrolaUctu = dotazSOpakovanim("GET", urlUcet, pokusy = 2)
        if (!kontrolaUctu.uspesne) {
            return if (kontrolaUctu.stavovyKod == 401 || kontrolaUctu.stavovyKod == 403) {
                Result.failure(Exception("Smazání účtu zamítnuto databází — aktualizuj prosím Rules ve Firebase."))
            } else {
                Result.failure(Exception("Nelze se spojit se serverem — zkontroluj připojení k internetu."))
            }
        }

        smazStul("stul_$mojeId")
        try {
            val turnaje = TournamentManager.synchronizujANactiRozvrhTurnaju()
            for (t in turnaje) {
                if (t.stav == "REGISTRACE" && t.jeHracPrihlasen(mojeId)) {
                    TournamentManager.odhlasSeZTurnaje(t.turnajId)
                }
            }
        } catch (_: Throwable) {
        }

        val nyni = ziskejAktualniCasMs()
        var kanonickyNick = nick

        val cerstvyUcet = dotazSOpakovanim("GET", urlUcet, pokusy = 2)
        if (cerstvyUcet.uspesne && cerstvyUcet.telo.isNotBlank() && cerstvyUcet.telo.trim() != "null") {
            val ucetObj = parsujJsonText(cerstvyUcet.telo) as? JsonPrvek.Objekt
            kanonickyNick = ucetObj?.retezec("nick", nick)?.ifBlank { nick } ?: nick
            val serverPinHash = ucetObj?.retezec("pinHash", "") ?: ""
            val efektivniPinHash = pinOtisk.ifEmpty { serverPinHash }

            val oznacUcet = """{"nick":${jsonEscape(kanonickyNick)},"pinHash":${jsonEscape(efektivniPinHash)},"deviceId":${jsonEscape(mojeId)},"score":0,"lastDailyDay":0,"lastSupportDay":0,"confirmDelete":true,"updatedAt":$nyni}"""
            val resOznacUcet = dotazSOpakovanim("PUT", urlUcet, oznacUcet, pokusy = 2)
            if (!resOznacUcet.uspesne) {
                return Result.failure(Exception("Nepodařilo se potvrdit smazání účtu na serveru (kód ${resOznacUcet.stavovyKod})."))
            }
            val resSmazUcet = dotazSOpakovanim("DELETE", urlUcet, pokusy = 2)
            if (!resSmazUcet.uspesne) {
                return Result.failure(Exception("Nepodařilo se dokončit výmaz účtu ze serveru (kód ${resSmazUcet.stavovyKod})."))
            }
        }

        val kliceHs = linkedSetOf(urlKodujKomponentu(nick), urlKodujKomponentu(kanonickyNick))
        for (kodovana in kliceHs) {
            val urlHs = "$FIREBASE_DB_ZAKLAD/high_scores/$ZEBRICEK_GAME_ID/$kodovana.json"
            val kontrolaHs = dotazSOpakovanim("GET", urlHs, pokusy = 2)
            if (kontrolaHs.uspesne && kontrolaHs.telo.isNotBlank() && kontrolaHs.telo.trim() != "null") {
                val oznacHs = """{"score":0,"deviceId":${jsonEscape(mojeId)},"confirmDelete":true,"updatedAt":$nyni}"""
                val resOznacHs = dotazSOpakovanim("PUT", urlHs, oznacHs, pokusy = 2)
                if (resOznacHs.uspesne) {
                    dotazSOpakovanim("DELETE", urlHs, pokusy = 2)
                }
            }
        }

        vymazAktivniKauciHry()
        vymazHistoriiVyplacenychRozdani()
        ulozPrezdivkuTrvale("")
        ulozPinOtiskTrvale("")
        ulozPosledniDenOdmeny(0)
        ulozPosledniDenPodpory(0)
        ulozLokalniTereziany(STARTOVNI_TEREZIANY)

        return Result.success("Účet „$kanonickyNick“ byl trvale smazán ze serveru i z tohoto zařízení.")
    }

    suspend fun synchronizujUcetPoStartu(): Int {
        val propadlaKauce = uzavriNeukoncenouKauciPoStartu()
        ziskejOverenyCasServeruMs()
        val dnes = aktualniCisloDne()

        var lokalniDen = nactiPosledniDenOdmeny()
        if (lokalniDen > dnes + 1) {
            lokalniDen = 0
            ulozPosledniDenOdmeny(0)
        }
        var lokalniPodporaDen = nactiPosledniDenPodpory()
        if (lokalniPodporaDen > dnes + 1) {
            lokalniPodporaDen = 0
            ulozPosledniDenPodpory(0)
        }

        val nick = nactiUlozenouPrezdivku()
        val pinOtisk = nactiUlozenyPinOtisk()
        val lokalni = nactiLokalniTereziany()
        if (nick.isBlank() || pinOtisk.isBlank()) return lokalni

        val mojeId = ziskejUnikatniIdZarizeni()
        val klicUctu = klicUctuProNick(nick)
        val urlUcet = "$FIREBASE_DB_ZAKLAD/card_accounts/$klicUctu.json"
        val odpoved = dotazSOpakovanim("GET", urlUcet, pokusy = 2)
        if (!odpoved.uspesne) return lokalni

        val nyni = odhadniAktualniServerovyCasMs()
        if (odpoved.telo.isBlank() || odpoved.telo.trim() == "null") {
            val teloUcet = """{"nick":${jsonEscape(nick)},"pinHash":${jsonEscape(pinOtisk)},"deviceId":${jsonEscape(mojeId)},"score":$lokalni,"lastDailyDay":$lokalniDen,"lastSupportDay":$lokalniPodporaDen,"updatedAt":$nyni}"""
            dotazSOpakovanim("PUT", urlUcet, teloUcet, pokusy = 2)
            return lokalni
        }

        val obj = parsujJsonText(odpoved.telo) as? JsonPrvek.Objekt ?: return lokalni
        if (obj.retezec("pinHash", "") == pinOtisk) {
            val surovyServerDen = obj.cisloInt("lastDailyDay", 0)
            val serverDen = if (surovyServerDen > dnes + 1) 0 else surovyServerDen.coerceAtLeast(0)
            val sjednocenyDen = max(lokalniDen, serverDen)
            if (sjednocenyDen != nactiPosledniDenOdmeny()) {
                ulozPosledniDenOdmeny(sjednocenyDen)
            }

            val surovyServerPodpora = obj.cisloInt("lastSupportDay", 0)
            val serverPodpora = if (surovyServerPodpora > dnes + 1) 0 else surovyServerPodpora.coerceAtLeast(0)
            val sjednocenaPodpora = max(lokalniPodporaDen, serverPodpora)
            if (sjednocenaPodpora != nactiPosledniDenPodpory()) {
                ulozPosledniDenPodpory(sjednocenaPodpora)
            }

            val serverSkore = obj.cisloInt("score", -1)
            val serverDeviceId = obj.retezec("deviceId", "")
            if (serverSkore >= 0) {
                val cistaServer = serverSkore.coerceIn(0, 999_999)
                if (!propadlaKauce && serverDeviceId.isNotEmpty() && serverDeviceId != mojeId) {
                    ulozLokalniTereziany(cistaServer)
                    if (sjednocenyDen != surovyServerDen || sjednocenaPodpora != surovyServerPodpora) {
                        odesliAktualniTerezianyDoZebricku(cistaServer)
                    }
                    return cistaServer
                } else if (propadlaKauce || lokalni != cistaServer || sjednocenyDen != surovyServerDen || sjednocenaPodpora != surovyServerPodpora) {
                    odesliAktualniTerezianyDoZebricku(lokalni)
                }
            }
        }
        return nactiLokalniTereziany()
    }

    suspend fun odesliAktualniTerezianyDoZebricku(novaCastka: Int) {
        val cistaCastka = novaCastka.coerceIn(0, 999_999)
        ulozLokalniTereziany(cistaCastka)
        val nick = nactiUlozenouPrezdivku()
        if (nick.isBlank()) return

        val mojeId = ziskejUnikatniIdZarizeni()
        val kodovana = urlKodujKomponentu(nick)
        val nyni = odhadniAktualniServerovyCasMs()
        val posledniDen = nactiPosledniDenOdmeny()
        val posledniPodpora = nactiPosledniDenPodpory()

        val urlHs = "$FIREBASE_DB_ZAKLAD/high_scores/$ZEBRICEK_GAME_ID/$kodovana.json"
        val teloHs = """{"score":$cistaCastka,"deviceId":${jsonEscape(mojeId)},"updatedAt":$nyni}"""
        dotazSOpakovanim("PUT", urlHs, teloHs, pokusy = 2)

        val pinOtisk = nactiUlozenyPinOtisk()
        if (pinOtisk.isNotEmpty()) {
            val urlUcet = "$FIREBASE_DB_ZAKLAD/card_accounts/${klicUctuProNick(nick)}.json"
            val teloUcet = """{"nick":${jsonEscape(nick)},"pinHash":${jsonEscape(pinOtisk)},"deviceId":${jsonEscape(mojeId)},"score":$cistaCastka,"lastDailyDay":$posledniDen,"lastSupportDay":$posledniPodpora,"updatedAt":$nyni}"""
            dotazSOpakovanim("PUT", urlUcet, teloUcet, pokusy = 2)
        }
    }

    suspend fun vyzvedniDenniOdmenu(): Result<Int> {
        ziskejOverenyCasServeruMs()
        val dnes = aktualniCisloDne()
        val posledni = nactiPosledniDenOdmeny().let { if (it > dnes + 1) 0 else it }
        if (dnes <= posledni) {
            return Result.failure(Exception("Dnešní odměnu už máš vyzvednutou — další bude připravena zítra."))
        }
        val novyZustatek = (nactiLokalniTereziany() + DENNI_ODMENA_TEREZIANY).coerceIn(0, 999_999)
        ulozPosledniDenOdmeny(dnes)
        odesliAktualniTerezianyDoZebricku(novyZustatek)
        return Result.success(novyZustatek)
    }

    suspend fun aktivujCisarskouPodporu(): Result<Int> {
        ziskejOverenyCasServeruMs()
        val aktualni = nactiLokalniTereziany()
        if (aktualni >= HRANICE_PODPORY_TEREZIANY) {
            return Result.failure(
                Exception("Císařská podpora se vyplácí jen při poklesu pod ${formatujTereziany(HRANICE_PODPORY_TEREZIANY)}.")
            )
        }
        val dnes = aktualniCisloDne()
        val posledniPodpora = nactiPosledniDenPodpory().let { if (it > dnes + 1) 0 else it }
        if (dnes <= posledniPodpora) {
            return Result.failure(
                Exception("Císařskou podporu lze využít nejvýše jednou denně — další bude připravena zítra.")
            )
        }
        ulozPosledniDenPodpory(dnes)
        odesliAktualniTerezianyDoZebricku(DOROVNANI_PODPORY_TEREZIANY)
        return Result.success(DOROVNANI_PODPORY_TEREZIANY)
    }

    suspend fun nactiZebricek(
        includeZeroScores: Boolean = false,
        limitTop: Int = 50
    ): List<ZaznamZebricku> {
        val url = "$FIREBASE_DB_ZAKLAD/high_scores/$ZEBRICEK_GAME_ID.json"
        val odpoved = dotazSOpakovanim("GET", url, pokusy = 2)
        if (!odpoved.uspesne || odpoved.telo.isBlank() || odpoved.telo.trim() == "null") {
            return emptyList()
        }

        val koren = parsujJsonText(odpoved.telo) as? JsonPrvek.Objekt ?: return emptyList()
        val mujNick = nactiUlozenouPrezdivku()
        val nactene = ArrayList<Pair<String, Int>>()

        for ((nick, hodnota) in koren.polozky) {
            val skore = when (hodnota) {
                is JsonPrvek.Objekt -> hodnota.cisloInt("score", 0)
                is JsonPrvek.Cislo -> hodnota.hodnota.toInt()
                else -> 0
            }
            if (includeZeroScores || skore > 0) {
                nactene.add(nick to skore)
            }
        }

        val serazene = nactene.sortedByDescending { it.second }
        val vsechny = serazene.mapIndexed { index, (nick, skore) ->
            ZaznamZebricku(
                poradi = index + 1,
                prezdivka = nick,
                tereziany = skore,
                jeLokalniHrac = mujNick.isNotBlank() && nick.equals(mujNick, ignoreCase = true)
            )
        }
        val bezpecnyLimit = limitTop.coerceAtLeast(1)
        val topSeznam = vsechny.take(bezpecnyLimit)
        if (mujNick.isBlank() || topSeznam.any { it.jeLokalniHrac }) {
            return topSeznam
        }
        val mujZaznam = vsechny.firstOrNull { it.jeLokalniHrac }
        return if (mujZaznam != null) topSeznam + mujZaznam else topSeznam
    }

    internal fun serializujSeznamHracu(hraci: List<HracUStolu>): String {
        return hraci.joinToString(";") { h ->
            val jmeno = h.prezdivka.replace("~", " ").replace(";", " ").replace("|", " ")
            "${h.deviceId}~${jmeno}~${h.tereziany}"
        }
    }

    internal fun deserializujSeznamHracu(text: String): List<HracUStolu> {
        if (text.isBlank()) return emptyList()
        return text.split(";").mapNotNull { polozka ->
            val casti = polozka.split("~")
            if (casti.size < 3) return@mapNotNull null
            HracUStolu(
                deviceId = casti[0],
                prezdivka = casti[1],
                tereziany = casti[2].toIntOrNull() ?: STARTOVNI_TEREZIANY
            )
        }
    }

    internal fun serializujMetaStolu(stul: OnlineStul): String {
        return serializujMapuPoli(
            listOf(
                "id" to stul.roomId,
                "naz" to stul.nazevStolu,
                "typ" to stul.typHry.idHry,
                "max" to stul.maxHracu.toString(),
                "pin" to stul.pinKod,
                "host" to stul.hostDeviceId,
                "stav" to stul.stavMistnosti.name,
                "hr" to serializujSeznamHracu(stul.hraci),
                "vyt" to stul.vytvorenoMs.toString(),
                "uk" to stul.ukoncenoKym,
                "tid" to stul.turnajId,
                "slot" to stul.slotZapasu.toString(),
                "cr" to stul.cisloRozdani.toString(),
                "celr" to stul.celkemRozdani.toString(),
                "sb" to stul.soucetBoduHracu.joinToString(","),
                "vp" to stul.variantaPravidel.kod,
                "rm" to stul.rezimMariase.kod
            )
        )
    }

    private fun parsujStulZJsonObjektu(fallbackId: String, obj: JsonPrvek.Objekt): OnlineStul? {
        val metaText = obj.retezec("meta", "")
        if (metaText.isBlank()) return null
        val r = PoleStavuReader(metaText)

        val roomId = r.text("id", fallbackId)
        val typHry = TypHry.dleId(r.text("typ", "PRSI"))
        val rezimMariase = if (typHry == TypHry.MARIAS) {
            val vychoziKod = if (r.cislo("max", 3) == 2) RezimMariase.LIZACI.kod else RezimMariase.VOLENY.kod
            RezimMariase.dleKodu(r.text("rm", vychoziKod))
        } else {
            RezimMariase.VOLENY
        }
        val vychoziMax = if (typHry == TypHry.MARIAS) rezimMariase.pocetHracu else typHry.povolenePoctyHracu.first()

        val stavText = obj.retezec("statusOverride", r.text("stav", "CEKANI"))
        val stavMistnosti = when (stavText) {
            "ABORTED_TIMEOUT", "UKONCENO_VYPADKEM" -> StavMistnosti.UKONCENO_VYPADKEM
            "PLAYING", "HRAJE_SE" -> StavMistnosti.HRAJE_SE
            "FINISHED", "DOHRANO" -> StavMistnosti.DOHRANO
            else -> StavMistnosti.CEKANI
        }
        val hraci = deserializujSeznamHracu(r.text("hr"))
        if (hraci.isEmpty()) return null

        val tepy = ArrayList<TepHrace>()
        val hbObj = obj.pole("heartbeats") as? JsonPrvek.Objekt
        if (hbObj != null) {
            for ((devId, prvekCasu) in hbObj.polozky) {
                val ts = (prvekCasu as? JsonPrvek.Cislo)?.hodnota?.toLong() ?: 0L
                if (ts > 0L) tepy.add(TepHrace(devId, ts))
            }
        }

        val souctyText = r.text("sb", "")
        val soucty = if (souctyText.isBlank()) {
            List(hraci.size.coerceAtLeast(r.cislo("max", vychoziMax))) { 0 }
        } else {
            souctyText.split(",").map { it.toIntOrNull() ?: 0 }
        }

        val ukoncenoOverride = obj.retezec("abortedBy", r.text("uk", ""))
        return OnlineStul(
            roomId = roomId,
            nazevStolu = r.text("naz", "Stůl"),
            typHry = typHry,
            maxHracu = r.cislo("max", vychoziMax),
            pinKod = r.text("pin", ""),
            hostDeviceId = r.text("host", hraci.first().deviceId),
            stavMistnosti = stavMistnosti,
            hraci = hraci,
            serializovanyStavHry = dekodujStavZeServeru(roomId, obj.retezec("state", "")),
            verzeStavu = obj.cisloInt("version", 0),
            zacatekTahuMs = obj.cisloLong("turnStartedAt", r.text("vyt").toLongOrNull() ?: 0L),
            vytvorenoMs = r.text("vyt").toLongOrNull() ?: 0L,
            ukoncenoKym = ukoncenoOverride,
            turnajId = r.text("tid", ""),
            slotZapasu = r.cislo("slot", -1),
            cisloRozdani = r.cislo("cr", 1),
            celkemRozdani = r.cislo("celr", 1),
            soucetBoduHracu = soucty,
            tepyHracu = tepy,
            variantaPravidel = VariantaPravidel.dleKodu(r.text("vp", VariantaPravidel.HOSPODSKA.kod)),
            rezimMariase = rezimMariase
        )
    }

    suspend fun nactiZiveStoly(): List<OnlineStul> {
        val url = "$FIREBASE_DB_ZAKLAD/card_rooms.json"
        val odpoved = dotazSOpakovanim("GET", url, pokusy = 2)
        if (!odpoved.uspesne || odpoved.telo.isBlank() || odpoved.telo.trim() == "null") {
            return emptyList()
        }
        val koren = parsujJsonText(odpoved.telo) as? JsonPrvek.Objekt ?: return emptyList()
        val nyni = ziskejAktualniCasMs()
        val stoly = ArrayList<OnlineStul>()

        for ((id, hodnota) in koren.polozky) {
            val obj = hodnota as? JsonPrvek.Objekt ?: continue
            val stul = parsujStulZJsonObjektu(id, obj) ?: continue
            val nejnovejsiTep = stul.tepyHracu.maxOfOrNull { it.casMs } ?: stul.vytvorenoMs
            val limitNeaktivityMs = when {
                stul.turnajId.isNotEmpty() -> 45 * 60_000L
                stul.stavMistnosti == StavMistnosti.CEKANI -> 90_000L
                else -> 5 * 60_000L
            }
            if (nyni - nejnovejsiTep > limitNeaktivityMs || stul.stavMistnosti == StavMistnosti.DOHRANO) {
                smazStul(stul.roomId)
                continue
            }
            if (stul.turnajId.isEmpty()) {
                stoly.add(stul)
            }
        }
        return stoly.sortedByDescending { it.vytvorenoMs }
    }

    suspend fun nactiKonkretniStul(roomId: String): OnlineStul? {
        if (roomId.isBlank()) return null
        val url = "$FIREBASE_DB_ZAKLAD/card_rooms/$roomId.json"
        val odpoved = dotazSOpakovanim("GET", url, pokusy = 2)
        if (!odpoved.uspesne || odpoved.telo.isBlank() || odpoved.telo.trim() == "null") {
            return null
        }
        val obj = parsujJsonText(odpoved.telo) as? JsonPrvek.Objekt ?: return null
        return parsujStulZJsonObjektu(roomId, obj)
    }

    suspend fun vytvorStul(
        nazevStolu: String,
        typHry: TypHry,
        pocetHracu: Int,
        pinKod: String = "",
        turnajId: String = "",
        slotZapasu: Int = -1,
        celkemRozdani: Int = 1,
        predvyplneniHraci: List<HracUStolu>? = null,
        variantaPravidel: VariantaPravidel = VariantaPravidel.HOSPODSKA,
        rezimMariase: RezimMariase = RezimMariase.VOLENY
    ): OnlineStul? {
        val mojeId = ziskejUnikatniIdZarizeni()
        val mujNick = nactiUlozenouPrezdivku().ifBlank { "Hráč" }
        val mojeTereziany = nactiLokalniTereziany()
        val roomId = if (turnajId.isNotEmpty()) {
            "turstul_${turnajId}_${slotZapasu.coerceAtLeast(0)}"
        } else {
            "stul_${mojeId}"
        }

        if (turnajId.isNotEmpty()) {
            val existujici = nactiKonkretniStul(roomId)
            if (existujici != null && existujici.serializovanyStavHry.isNotBlank()) {
                return existujici
            }
        }

        val efektivniRezimMariase = if (typHry == TypHry.MARIAS) {
            if (turnajId.isNotEmpty()) RezimMariase.VOLENY else rezimMariase
        } else {
            RezimMariase.VOLENY
        }
        val efektivniPocetHracu = if (typHry == TypHry.MARIAS) {
            efektivniRezimMariase.pocetHracu
        } else {
            pocetHracu
        }
        val vychoziNazev = if (typHry == TypHry.MARIAS) {
            "${efektivniRezimMariase.plnyNazev} — $mujNick"
        } else {
            "${typHry.nazev} — $mujNick"
        }

        val nyni = ziskejAktualniCasMs()
        val seznamHracu = predvyplneniHraci ?: listOf(HracUStolu(mojeId, mujNick, mojeTereziany))
        val prvniZivyHost = seznamHracu.firstOrNull { !jeBotDeviceId(it.deviceId) }?.deviceId
            ?: seznamHracu.first().deviceId
        val cistyPin = pinKod.trim()
        zapamatujPinStolu(roomId, cistyPin)
        val ulozenyPinProMeta = if (cistyPin.isNotEmpty()) vypoctiOtiskPinuStolu(roomId, cistyPin) else ""

        val stul = OnlineStul(
            roomId = roomId,
            nazevStolu = nazevStolu.ifBlank { vychoziNazev },
            typHry = typHry,
            maxHracu = efektivniPocetHracu,
            pinKod = ulozenyPinProMeta,
            hostDeviceId = prvniZivyHost,
            stavMistnosti = StavMistnosti.CEKANI,
            hraci = seznamHracu,
            serializovanyStavHry = "",
            verzeStavu = 0,
            zacatekTahuMs = nyni,
            vytvorenoMs = nyni,
            ukoncenoKym = "",
            turnajId = turnajId,
            slotZapasu = slotZapasu,
            cisloRozdani = 1,
            celkemRozdani = celkemRozdani,
            soucetBoduHracu = List(efektivniPocetHracu) { 0 },
            tepyHracu = seznamHracu.filterNot { jeBotDeviceId(it.deviceId) }.map { TepHrace(it.deviceId, nyni) },
            variantaPravidel = variantaPravidel,
            rezimMariase = efektivniRezimMariase
        )

        val meta = serializujMetaStolu(stul)
        val hbPolo = seznamHracu
            .filterNot { jeBotDeviceId(it.deviceId) }
            .joinToString(",") { "${jsonEscape(it.deviceId)}:$nyni" }
        val telo = """{"meta":${jsonEscape(meta)},"state":"","version":0,"turnStartedAt":$nyni,"heartbeats":{$hbPolo}}"""

        val odpoved = dotazSOpakovanim("PUT", "$FIREBASE_DB_ZAKLAD/card_rooms/$roomId.json", telo)
        if (!odpoved.uspesne) return null

        return if (seznamHracu.size == efektivniPocetHracu) {
            rozdejASpustStul(stul, zacinajiciIndex = 0) ?: stul
        } else {
            stul
        }
    }

    suspend fun prisedniKeStolu(roomId: String, zadanyPin: String = ""): Result<OnlineStul> {
        val aktualni = nactiKonkretniStul(roomId)
            ?: return Result.failure(Exception("Stůl již neexistuje."))
        val mojeId = ziskejUnikatniIdZarizeni()

        if (aktualni.hraci.any { it.deviceId == mojeId }) {
            odesliTepSpojeni(roomId)
            return Result.success(aktualni)
        }
        if (aktualni.stavMistnosti != StavMistnosti.CEKANI) {
            return Result.failure(Exception("Hra u tohoto stolu již probíhá."))
        }
        if (aktualni.hraci.size >= aktualni.maxHracu) {
            return Result.failure(Exception("Stůl je již plně obsazen."))
        }
        if (aktualni.jeSoukromy && !overPinSoukromehoStolu(roomId, aktualni.pinKod, zadanyPin)) {
            return Result.failure(Exception("Nesprávný PIN soukromého stolu."))
        }
        if (aktualni.jeSoukromy) {
            zapamatujPinStolu(roomId, zadanyPin)
        }

        val mujNick = nactiUlozenouPrezdivku().ifBlank { "Hráč" }
        val mojeTereziany = nactiLokalniTereziany()
        val noviHraci = aktualni.hraci + HracUStolu(mojeId, mujNick, mojeTereziany)
        val upraveny = aktualni.copy(hraci = noviHraci)
        val meta = serializujMetaStolu(upraveny)
        val patchTelo = """{"meta":${jsonEscape(meta)}}"""

        val zapis = dotazSOpakovanim("PATCH", "$FIREBASE_DB_ZAKLAD/card_rooms/$roomId.json", patchTelo)
        if (!zapis.uspesne) {
            return Result.failure(Exception("Nepodařilo se přisednout — zkontroluj připojení."))
        }
        odesliTepSpojeni(roomId)
        return Result.success(upraveny)
    }

    suspend fun opustStul(roomId: String) {
        if (roomId.isBlank()) return
        val aktualni = nactiKonkretniStul(roomId) ?: return
        val mojeId = ziskejUnikatniIdZarizeni()

        if (aktualni.turnajId.isNotEmpty()) {
            return
        }

        if (aktualni.hostDeviceId == mojeId || aktualni.hraci.size <= 1) {
            smazStul(roomId)
            return
        }

        val zbyliHraci = aktualni.hraci.filterNot { it.deviceId == mojeId }
        if (zbyliHraci.isEmpty()) {
            smazStul(roomId)
            return
        }

        provedSitovyDotaz("DELETE", "$FIREBASE_DB_ZAKLAD/card_rooms/$roomId/heartbeats/$mojeId.json")
        val nyni = ziskejAktualniCasMs()
        val upraveny = aktualni.copy(
            stavMistnosti = StavMistnosti.CEKANI,
            hraci = zbyliHraci,
            serializovanyStavHry = "",
            verzeStavu = aktualni.verzeStavu + 1,
            zacatekTahuMs = nyni
        )
        val meta = serializujMetaStolu(upraveny)
        val patch = """{"meta":${jsonEscape(meta)},"state":"","version":${upraveny.verzeStavu},"turnStartedAt":$nyni,"statusOverride":"CEKANI"}"""
        dotazSOpakovanim("PATCH", "$FIREBASE_DB_ZAKLAD/card_rooms/$roomId.json", patch, pokusy = 2)
    }

    private suspend fun vygenerujBalicekPresWorkerNeboLokalne(
        roomId: String,
        typHry: TypHry,
        hraci: List<HracUStolu>
    ): List<Karta> {
        val idsJson = hraci.joinToString(",") { jsonEscape(it.deviceId) }
        val workerTypHry = if (typHry == TypHry.MARIAS && hraci.size == 2) {
            TypHry.SEDMA.idHry
        } else {
            typHry.idHry
        }
        val req = """{"roomId":${jsonEscape(roomId)},"gameType":${jsonEscape(workerTypHry)},"playerIds":[$idsJson]}"""
        val workerRes = provedSitovyDotaz("POST", "$CLOUDFLARE_WORKER_URL/deal", req)
        if (workerRes.uspesne) {
            val dealRes = provedSitovyDotaz("GET", "$FIREBASE_DB_ZAKLAD/card_rooms/$roomId/deal.json")
            if (dealRes.uspesne && dealRes.telo.isNotBlank() && dealRes.telo.trim() != "null") {
                provedSitovyDotaz("DELETE", "$FIREBASE_DB_ZAKLAD/card_rooms/$roomId/deal.json")
                val dealObj = parsujJsonText(dealRes.telo) as? JsonPrvek.Objekt
                val handsObj = dealObj?.pole("hands") as? JsonPrvek.Objekt
                if (dealObj != null && handsObj != null) {
                    val slozeny = ArrayList<Karta>(32)
                    for (h in hraci) {
                        slozeny.addAll(retezecNaKarty(handsObj.retezec(h.deviceId, "")))
                    }
                    val top = Karta.zKodu(dealObj.retezec("topCard", ""))
                    if (top != null) slozeny.add(top)
                    slozeny.addAll(retezecNaKarty(dealObj.retezec("stock", "")))
                    if (slozeny.size == 32) {
                        return slozeny
                    }
                }
            }
        }
        return Karta.vytvorZamichanyBalicek()
    }

    suspend fun rozdejASpustStul(
        stul: OnlineStul,
        zacinajiciIndex: Int,
        noveCisloRozdani: Int = stul.cisloRozdani,
        noveSouctyBodu: List<Int> = stul.soucetBoduHracu,
        aktualizovaniHraci: List<HracUStolu> = stul.hraci
    ): OnlineStul? {
        if (aktualizovaniHraci.size < stul.maxHracu) return null
        if (stul.stavMistnosti == StavMistnosti.CEKANI) {
            val cerstvy = nactiKonkretniStul(stul.roomId)
            if (cerstvy != null && cerstvy.stavMistnosti == StavMistnosti.HRAJE_SE && cerstvy.serializovanyStavHry.isNotBlank()) {
                return cerstvy
            }
        }
        val jmena = aktualizovaniHraci.map { it.prezdivka }
        val zivi = aktualizovaniHraci.map { !jeBotDeviceId(it.deviceId) }
        val balicek = vygenerujBalicekPresWorkerNeboLokalne(stul.roomId, stul.typHry, aktualizovaniHraci)
        val vp = stul.variantaPravidel
        val stavRetezec = when (stul.typHry) {
            TypHry.PRSI -> PrsiEngine.novaHra(
                jmenaHracu = jmena,
                predmichanyBalicek = balicek,
                zacinajiciHrac = zacinajiciIndex,
                variantaPravidel = vp,
                ziviHraci = zivi
            ).doKompaktnihoRetezce()
            TypHry.SEDMA -> SedmaEngine.novaHra(jmena, balicek, zacinajiciIndex, vp).doKompaktnihoRetezce()
            TypHry.MARIAS -> MariasEngine.novaHra(
                jmenaHracu = jmena,
                indexForhonta = zacinajiciIndex,
                predmichanyBalicek = balicek,
                variantaPravidel = vp,
                rezimMariase = stul.rezimMariase
            ).doKompaktnihoRetezce()
        }
        val nyni = ziskejAktualniCasMs()
        val novyStul = stul.copy(
            stavMistnosti = StavMistnosti.HRAJE_SE,
            hraci = aktualizovaniHraci,
            serializovanyStavHry = stavRetezec,
            verzeStavu = stul.verzeStavu + 1,
            zacatekTahuMs = nyni,
            cisloRozdani = noveCisloRozdani,
            soucetBoduHracu = noveSouctyBodu
        )
        val meta = serializujMetaStolu(novyStul)
        val kodovanyStav = zakodujStavProServer(stul.roomId, stavRetezec)
        val patch = """{"meta":${jsonEscape(meta)},"state":${jsonEscape(kodovanyStav)},"version":${novyStul.verzeStavu},"turnStartedAt":$nyni,"statusOverride":"HRAJE_SE"}"""
        val res = dotazSOpakovanim("PATCH", "$FIREBASE_DB_ZAKLAD/card_rooms/${stul.roomId}.json", patch)
        return if (res.uspesne) novyStul else null
    }

    suspend fun odesliTahHry(
        stul: OnlineStul,
        novySerializovanyStav: String
    ): OnlineStul? {
        val nyni = ziskejAktualniCasMs()
        val novaVerze = stul.verzeStavu + 1
        val kodovanyStav = zakodujStavProServer(stul.roomId, novySerializovanyStav)
        val patch = """{"state":${jsonEscape(kodovanyStav)},"version":$novaVerze,"turnStartedAt":$nyni}"""
        val odpoved = dotazSOpakovanim(
            metoda = "PATCH",
            url = "$FIREBASE_DB_ZAKLAD/card_rooms/${stul.roomId}.json",
            jsonTelo = patch,
            pokusy = 3
        )
        return if (odpoved.uspesne) {
            stul.copy(
                serializovanyStavHry = novySerializovanyStav,
                verzeStavu = novaVerze,
                zacatekTahuMs = nyni
            )
        } else {
            null
        }
    }

    suspend fun nahradNepritomnehoHraceBotemUStolu(
        stul: OnlineStul,
        odpojeneDeviceId: String
    ): OnlineStul? {
        val idx = stul.hraci.indexOfFirst { it.deviceId == odpojeneDeviceId }
        if (idx < 0 || jeBotDeviceId(odpojeneDeviceId)) return stul

        val pouzitaIdBotu = stul.hraci.map { it.deviceId }.toSet()
        val volniBoti = TURNAJOVI_BOTI.filter { it.first !in pouzitaIdBotu }
        val nahradnik = if (volniBoti.isNotEmpty()) {
            var seed = stul.vytvorenoMs xor ((idx + 1).toLong() * 2654435761L)
            for (ch in stul.roomId) {
                seed = (seed xor ch.code.toLong()) * 0x100000001b3L
            }
            volniBoti[Random(if (seed == 0L) 1L else seed).nextInt(volniBoti.size)]
        } else {
            "bot_zaskok_$idx" to "Zaskakující Bot"
        }

        val noviHraci = stul.hraci.mapIndexed { i, h ->
            if (i == idx) HracUStolu(nahradnik.first, nahradnik.second, STARTOVNI_TEREZIANY) else h
        }
        val novyHost = noviHraci.firstOrNull { !jeBotDeviceId(it.deviceId) }?.deviceId
            ?: stul.hostDeviceId

        val nyni = ziskejAktualniCasMs()
        val jmena = noviHraci.map { it.prezdivka }
        val zivi = noviHraci.map { !jeBotDeviceId(it.deviceId) }
        val novyStavHry = when (stul.typHry) {
            TypHry.PRSI -> {
                val staryPrsi = PrsiEngine.zKompaktnihoRetezce(stul.serializovanyStavHry)
                if (staryPrsi != null) {
                    val sNovymiZivymi = staryPrsi.copy(jmenaHracu = jmena, ziviHraci = zivi)
                    if (!sNovymiZivymi.jeKonec &&
                        sNovymiZivymi.poradiDohrani.isNotEmpty() &&
                        !PrsiEngine.maPokracovatDohravani(
                            variantaPravidel = sNovymiZivymi.variantaPravidel,
                            pocetHracu = sNovymiZivymi.pocetHracu,
                            ruce = sNovymiZivymi.ruceHracu,
                            poradiDohrani = sNovymiZivymi.poradiDohrani,
                            ziviHraci = zivi
                        )
                    ) {
                        sNovymiZivymi.copy(
                            jeKonec = true,
                            aktivniSedmyPocet = 0,
                            aktivniEsoStoji = false,
                            cekaNaVolbuBarvy = false,
                            indexViteze = sNovymiZivymi.poradiDohrani.first(),
                            posledniHlaska = "Zbyli pouze boti — partie je dohrána!"
                        ).doKompaktnihoRetezce()
                    } else {
                        sNovymiZivymi.doKompaktnihoRetezce()
                    }
                } else {
                    stul.serializovanyStavHry
                }
            }
            TypHry.SEDMA -> SedmaEngine.zKompaktnihoRetezce(stul.serializovanyStavHry)
                ?.copy(jmenaHracu = jmena)?.doKompaktnihoRetezce() ?: stul.serializovanyStavHry
            TypHry.MARIAS -> MariasEngine.zKompaktnihoRetezce(stul.serializovanyStavHry)
                ?.copy(jmenaHracu = jmena)?.doKompaktnihoRetezce() ?: stul.serializovanyStavHry
        }

        val upraveny = stul.copy(
            hostDeviceId = novyHost,
            stavMistnosti = StavMistnosti.HRAJE_SE,
            hraci = noviHraci,
            serializovanyStavHry = novyStavHry,
            verzeStavu = stul.verzeStavu + 1,
            zacatekTahuMs = nyni,
            ukoncenoKym = ""
        )
        val meta = serializujMetaStolu(upraveny)
        val kodovanyStav = zakodujStavProServer(stul.roomId, novyStavHry)
        val patch = """{"meta":${jsonEscape(meta)},"state":${jsonEscape(kodovanyStav)},"version":${upraveny.verzeStavu},"turnStartedAt":$nyni,"statusOverride":"HRAJE_SE"}"""
        val res = dotazSOpakovanim("PATCH", "$FIREBASE_DB_ZAKLAD/card_rooms/${stul.roomId}.json", patch, pokusy = 2)
        return if (res.uspesne) upraveny else null
    }

    suspend fun odesliTepSpojeni(roomId: String) {
        if (roomId.isBlank()) return
        val mojeId = ziskejUnikatniIdZarizeni()
        val nyni = ziskejAktualniCasMs()
        provedSitovyDotaz(
            metoda = "PUT",
            cilovaUrl = "$FIREBASE_DB_ZAKLAD/card_rooms/$roomId/heartbeats/$mojeId.json",
            jsonTelo = nyni.toString()
        )
    }

    suspend fun ukonciStulProVypadek(stul: OnlineStul, jmenoOdpojeneho: String): OnlineStul {
        provedSitovyDotaz(
            "POST",
            "$CLOUDFLARE_WORKER_URL/check-timeout",
            """{"roomId":${jsonEscape(stul.roomId)}}"""
        )
        val upraveny = stul.copy(
            stavMistnosti = StavMistnosti.UKONCENO_VYPADKEM,
            ukoncenoKym = jmenoOdpojeneho
        )
        val meta = serializujMetaStolu(upraveny)
        val patch = """{"meta":${jsonEscape(meta)},"statusOverride":"ABORTED_TIMEOUT","abortedBy":${jsonEscape(jmenoOdpojeneho)}}"""
        dotazSOpakovanim("PATCH", "$FIREBASE_DB_ZAKLAD/card_rooms/${stul.roomId}.json", patch, pokusy = 2)
        return upraveny
    }

    suspend fun smazStul(roomId: String) {
        if (roomId.isBlank()) return
        provedSitovyDotaz("DELETE", "$FIREBASE_DB_ZAKLAD/card_rooms/$roomId.json")
    }

    suspend fun zapisVysledekTurnajovehoZapasu(
        turnajId: String,
        slotZapasu: Int,
        vitezDeviceId: String,
        vitezJmeno: String,
        druhyDeviceId: String = "",
        druhyJmeno: String = ""
    ) {
        TournamentManager.zapisVysledekZapasu(
            turnajId = turnajId,
            slotZapasu = slotZapasu,
            vitezDeviceId = vitezDeviceId,
            vitezJmeno = vitezJmeno,
            druhyDeviceId = druhyDeviceId,
            druhyJmeno = druhyJmeno
        )
    }
}
