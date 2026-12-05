package com.ana.keyboard

/** Curated offline catalog. Keywords cover common English, German and Hinglish searches. */
object EmojiCatalog {
    data class Entry(val glyph: String, val category: String, val keywords: String, val tones: Boolean = false)
    val categories = listOf("Recent", "Faces", "People", "Nature", "Food", "Travel", "Objects", "Symbols")
    val entries: List<Entry> = buildList {
        fun group(category: String, source: String, tones: Boolean = false) {
            source.split('|').forEach { item ->
                val parts = item.trim().split(' ', limit = 2)
                if (parts.size == 2) add(Entry(parts[0], category, parts[1], tones))
            }
        }
        group("Faces", "😀 smile happy glücklich khush|😃 grin|😄 smile laugh lachen|😁 beaming happy|😆 laugh haha|😅 sweat nervous|😂 tears joy lachen haha|🤣 rolling laugh lol|😊 blush happy danke|😇 angel engel|🙂 smile freundlich|🙃 upside down|😉 wink zwinkern|😌 relieved entspannt|😍 love heart eyes liebe pyaar|🥰 love verliebt|😘 kiss kuss|😋 tasty lecker|😛 tongue zunge|😜 wink tongue|🤪 crazy verrückt|🤨 eyebrow skeptical|🧐 monocle|🤓 nerd|😎 cool sunglasses sonnenbrille|🥳 party feiern|😏 smirk|😒 unimpressed|😞 disappointed enttäuscht|😔 sad traurig udaas|😟 worried|😕 confused|🙁 frown|😣 persevere|😫 tired müde|🥺 please bitte|😢 cry weinen rona|😭 crying tears|😤 frustrated|😠 angry wütend gussa|😡 rage|🤬 curse|🤯 mind blown|😳 flushed|🥵 hot heiß garmi|🥶 cold kalt sardi|😱 scream scared angst|😨 fear|😰 anxious|😥 sad sweat|🤗 hug umarmung|🤔 think denken soch|🤭 giggle|🤫 quiet leise chup|🤥 lie|😶 silent|😐 neutral|😑 expressionless|😬 grimace|🙄 eye roll|😯 surprised|😴 sleep schlafen neend|🤒 sick krank|🤢 nausea|🤮 vomit|🤧 sneeze|😷 mask|🤠 cowboy|🥹 tears happy|🫠 melting")
        group("People", "👍 thumbs up like gut okay|👎 thumbs down bad schlecht|👏 clap applause beifall|🙌 celebrate hooray|🙏 pray thanks danke bitte namaste shukriya|👌 okay perfect|✌️ victory peace frieden|🤞 fingers crossed glück|👋 wave hello hallo tschüss bye|✋ stop hand|🤚 raised hand|👊 fist bump|✊ fist|🤝 handshake agreement|💪 strong muscle stark|🫶 heart hands liebe", true)
        group("People", "🫡 salute|👶 baby kind|👦 boy junge ladka|👧 girl mädchen ladki|👨 man mann|👩 woman frau|🧑 person mensch|👨‍👩‍👦 family familie parivaar|👀 eyes augen|🧠 brain gehirn|👑 crown krone")
        group("Nature", "🐶 dog hund kutta|🐱 cat katze billi|🐭 mouse maus|🐹 hamster|🐰 rabbit hase|🦊 fox fuchs|🐻 bear bär|🐼 panda|🐨 koala|🐯 tiger|🦁 lion löwe|🐮 cow kuh gaay|🐷 pig schwein|🐸 frog frosch|🐵 monkey affe|🐔 chicken huhn|🐧 penguin pinguin|🐦 bird vogel|🦋 butterfly schmetterling|🐝 bee biene|🐢 turtle schildkröte|🐘 elephant elefant|🦒 giraffe|🦓 zebra|🐿️ squirrel eichhörnchen|🌸 blossom blume|🌹 rose flower blume phool|🌻 sunflower|🌲 tree baum ped|🌴 palm|🍀 luck glück|☀️ sun sonne suraj|🌙 moon mond chand|⭐ star stern|🌈 rainbow regenbogen|🌧️ rain regen baarish|❄️ snow schnee|🔥 fire feuer aag|🌊 water wave wasser")
        group("Food", "🍎 apple apfel seb|🍌 banana banane kela|🍇 grapes trauben|🍓 strawberry erdbeere|🍉 watermelon melone|🍊 orange|🍋 lemon zitrone|🥭 mango|🥑 avocado|🥕 carrot karotte|🥦 broccoli brokkoli|🍞 bread brot roti|🧀 cheese käse paneer|🍕 pizza|🍔 burger|🍟 fries pommes|🍚 rice reis chawal|🍛 curry dal|🥗 salad salat|🍰 cake kuchen|🎂 birthday geburtstag cake|🍦 ice cream eis|🍫 chocolate schokolade|🍿 popcorn|☕ coffee kaffee chai tea|🍵 tea tee|🥛 milk milch doodh|🥤 drink getränk|🥂 cheers prost")
        group("Travel", "🚗 car auto gaadi|🚕 taxi|🚌 bus|🚆 train zug bahn|🚲 bicycle fahrrad|✈️ airplane flugzeug reisen|🚀 rocket rakete|🚢 ship schiff|🏠 home haus ghar|🏫 school schule|🏢 office büro|🏥 hospital krankenhaus|🏖️ beach strand|🏔️ mountain berg|🗺️ map karte|🌍 earth world welt|🇩🇪 germany deutschland|🇮🇳 india indien bharat|🇬🇧 britain english|🇸🇬 singapore")
        group("Objects", "🎉 party celebrate feiern|🎊 confetti|🎁 gift geschenk|🎈 balloon ballon|⚽ football fußball|🏏 cricket|🏆 trophy pokal|🎮 game spiel|🎨 art kunst|🎵 music musik|🎧 headphones kopfhörer|📱 phone handy|💻 laptop computer|📷 camera kamera|💡 idea idee|📚 books bücher|✏️ pencil stift|📅 calendar kalender|⏰ alarm wecker|💰 money geld|💳 card karte|🔑 key schlüssel|🔒 lock schloss|🛠️ tools werkzeug|🧸 teddy")
        group("Symbols", "❤️ love heart liebe pyaar|🧡 orange heart|💛 yellow heart|💚 green heart|💙 blue heart|💜 purple heart|🖤 black heart|🤍 white heart|💔 broken heart traurig|💕 hearts|💯 hundred perfect|✨ sparkle stars|🌟 glowing star|✅ yes correct richtig ja haan|❌ no wrong falsch nein nahi|❓ question frage|❗ exclamation achtung|⚠️ warning warnung|♻️ recycle|🕉️ om hindu|☮️ peace frieden|∞ infinity")
    }
    private val toneSuffixes = listOf("", "🏻", "🏼", "🏽", "🏾", "🏿")
    fun variants(entry: Entry): List<String> = if (!entry.tones) listOf(entry.glyph) else toneSuffixes.map { if (it.isEmpty()) entry.glyph else entry.glyph.replace("️", "") + it }
    private val knownGlyphs: Set<String> by lazy { entries.flatMap(::variants).toSet() }
    fun known(glyph: String): Boolean = glyph in knownGlyphs
    fun search(query: String, category: String, recent: List<String>): List<String> {
        val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty() && category == "Recent") return recent.filter(::known).distinct()
        return entries.filter { (words.isNotEmpty() || category == it.category || category == "Recent") &&
            words.all { word -> (it.keywords + " " + it.glyph + " " + it.category).contains(word, true) } }.map { it.glyph }
    }
}
