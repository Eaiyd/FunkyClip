package com.funkyclip.app.core

enum class ViralStylePreset(val label: String, val instruction: String) {
    BALANCED(
        "Balanced",
        "Prioritize clips with a strong opening hook, emotional payoff, clarity, and standalone shareability."
    ),
    FUNNY(
        "Funny",
        "Prioritize hilarious moments, jokes, witty comebacks, awkward laughs, and punchlines."
    ),
    HOT_TAKE(
        "Hot Take",
        "Prioritize bold opinions, debates, controversial statements, and strong disagreements."
    ),
    STORY(
        "Story",
        "Prioritize engaging mini-stories, plot twists, personal confessions, and emotional peaks."
    ),
    MOTIVATIONAL(
        "Motivational",
        "Prioritize inspiring quotes, mindset shifts, breakthrough lessons, and energetic delivery."
    ),
    EDUCATIONAL(
        "Educational",
        "Prioritize surprising facts, actionable tips, clear step-by-step insights, and 'aha' moments."
    )
}
