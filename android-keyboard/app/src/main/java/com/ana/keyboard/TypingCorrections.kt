package com.ana.keyboard

/** Only explicit, common slips are eligible for the constant-time Space-key path. */
object TypingCorrections {
    private val common = mapOf(
        "teh" to "the", "hte" to "the", "adn" to "and", "thsi" to "this", "taht" to "that",
        "recieve" to "receive", "becuase" to "because", "wiht" to "with",
        "goood" to "good", "yhing" to "thing", "wuth" to "with",
        "dont" to "don't", "doesnt" to "doesn't", "didnt" to "didn't", "isnt" to "isn't",
        "arent" to "aren't", "wasnt" to "wasn't", "werent" to "weren't",
        "havent" to "haven't", "hasnt" to "hasn't", "hadnt" to "hadn't",
        "couldnt" to "couldn't", "wouldnt" to "wouldn't", "shouldnt" to "shouldn't",
        "youre" to "you're", "theyre" to "they're", "youve" to "you've", "weve" to "we've"
    )
    fun replacement(word: String): String? = common[word.lowercase()]
}
