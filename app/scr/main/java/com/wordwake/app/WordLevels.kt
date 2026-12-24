package com.wordwake.app

/** CEFR tagging is based on curated headword sets; unknown online words stay unclassified. */
object WordLevels {
    private val c1 = setOf(
        "abundant", "ambiguous", "arbitrary", "attain", "cease", "coherent", "coincide",
        "commence", "compensate", "comprehensive", "comprise", "confer", "conform",
        "consequently", "considerable", "constitute", "constrain", "contemporary",
        "contradict", "controversial", "convey", "crucial", "dedicate", "derive",
        "diminish", "disclose", "distinct", "dominate", "eliminate", "emphasis",
        "enhance", "equivalent", "exceed", "explicit", "facilitate", "feasible",
        "fluctuate", "hence", "hypothesis", "incentive", "inevitable", "infer",
        "insight", "integrate", "manipulate", "marginal", "nevertheless", "notion",
        "perceive", "persist", "plausible", "preliminary", "presume", "prohibit",
        "proportion", "pursue", "rational", "reluctant", "rigorous", "solely",
        "subsequent", "substantial", "subtle", "thereby", "thorough", "ultimate",
        "undergo", "undertake", "whereas", "withstand", "yield", "accountability",
        "articulate", "contemplate", "deteriorate", "disrupt", "endorse", "outweigh",
        "profound", "scarce", "undermine", "unprecedented", "versatile"
    )
    private val b2 = setOf(
        "abandon", "accelerate", "accommodate", "accomplish", "acknowledge", "acquire",
        "adapt", "adequate", "adjacent", "advocate", "allocate", "alter", "anticipate",
        "apparent", "assess", "assume", "aware", "beneficial", "bias", "circumstance",
        "clarify", "collapse", "compile", "conflict", "consult", "consume", "convincing",
        "decline", "demonstrate", "detect", "diverse", "emerge", "enable", "encounter",
        "ensure", "establish", "estimate", "evaluate", "evident", "evolve", "exclude",
        "expand", "furthermore", "generate", "genuine", "gradually", "guarantee",
        "illustrate", "imply", "initial", "interpret", "justify", "maintain", "mechanism",
        "modify", "monitor", "mutual", "obtain", "obvious", "outcome", "overall",
        "potential", "precise", "priority", "proceed", "promote", "recover", "relevant",
        "remarkable", "require", "resolve", "retain", "reveal", "significant", "specify",
        "stable", "strategy", "sufficient", "substitute", "sustainable", "tendency",
        "temporary", "transform", "unique", "valid", "vary", "widespread", "withdraw",
        "comprehensive", "consequence", "consistent", "contribute", "determine", "evidence",
        "factor", "feature", "function", "impact", "indicate", "issue", "occur", "participate", "respond", "similar", "source"
    )
    fun levelFor(word: String): String = when (word.lowercase().trim()) {
        in c1 -> "C1"
        in b2 -> "B2"
        else -> "Diğer"
    }
}

