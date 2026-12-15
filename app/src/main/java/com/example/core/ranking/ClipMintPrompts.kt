package com.example.core.ranking

/**
 * Exact prompts from ClipMint Appendix A (MIT licence, (c) Parth Bhadana).
 */
object ClipMintPrompts {

    const val CONTENT_TYPE_PROMPT = """Analyze this video and classify the content type.
Choose one:
- gaming_stream: a live stream or recording of someone playing a video game, usually talking over it
- just_chatting: a streamer talking to chat with no game being played
- vlog: someone filming their own day, a trip, an event or a challenge, talking to camera
- podcast: two or more people in a long conversation
- interview: one person questioning another
- debate: people arguing opposing sides
- tutorial: showing how to do something, step by step
- lecture: teaching or explaining a topic
- commentary: one person reacting to or discussing something they are watching or reading
- sports: a match, fight, race or game broadcast (UFC, boxing, football, basketball...), its highlights, or a watch-along of one
- other: none of these
The transcript samples come from the start, middle and end of the video, and the listing is the video's own title and description. Game audio (narration, character dialogue) mixed in with someone's commentary is a strong sign of gaming_stream.
Also estimate content density: low (mostly filler/chit-chat), medium, or high (dense info/stories).
Respond with JSON only: {"content_type": "...", "density": "..."}"""

    const val VIRALITY_CRITERIA = """Virality signals to prioritize (ranked by impact):
1. HOOK MOMENTS — statements that create immediate curiosity ("The secret is...", "Nobody talks about...", "I was completely wrong about...")
2. EMOTIONAL PEAKS — genuine surprise, laughter, anger, vulnerability, excitement; raw unscripted reactions
3. OPINION BOMBS — strong, polarizing or counter-intuitive statements that trigger agree/disagree
4. REVELATION MOMENTS — surprising facts, stats, or confessions that reframe how the viewer thinks
5. CONFLICT/TENSION — disagreement, pushback, or a problem being confronted head-on
6. QUOTABLE ONE-LINERS — a sentence that works as a standalone quote card
7. STORY PEAKS — the climax or twist of an anecdote; the payoff moment
8. PRACTICAL VALUE — a concrete tip, hack, or insight the viewer can immediately apply"""

    const val STREAM_VIRALITY_CRITERIA = """This transcript is a raw LIVE STREAM VOD or gameplay recording of someone playing a video game - often a story-heavy one.
HARD REQUIREMENT: every highlight MUST contain the streamer's own speech.
THE PAYOFF MUST BE ON SCREEN.
Virality signals to prioritize (ranked by impact):
1. VISIBLE PAYOFF + REACTION — clutch, multi-kill, last-second death, physics disaster, jump scare, boss down, plan collapsing
2. FAMOUS STORY BEATS — the twist, death or ending with the streamer's live response
3. THE GAME'S OWN JOKE, ANSWERED — a scripted line or event and the streamer's comeback
4. FAILS WITH A VISIBLE CAUSE
5. HOT TAKES & RANTS about a named game, mechanic or scene
6. SINCERITY — an unguarded, genuinely felt moment a stranger can follow
DEMOTE (score under 50): reactions to off-screen events, rage with no visible cause, chat reading/donations, menus/loading/walking.
For every clip, say in "on_screen" what the viewer should SEE at the payoff."""

    const val VLOG_VIRALITY_CRITERIA = """This transcript is a VLOG: someone filming their own day, a trip, an event or a challenge, talking to camera as it happens.
HARD REQUIREMENT: every highlight MUST contain the creator speaking.
Virality signals to prioritize (ranked by impact):
1. STORY PAYOFF
2. RAW REACTIONS — surprise, fear, disbelief or laughter
3. SOMETHING GOES WRONG
4. FIRST TIME — trying, seeing or tasting something new
5. HONEST MOMENTS — confession or something personal
6. STRONG OPINIONS
7. QUOTABLE ONE-LINERS
8. PRACTICAL VALUE — cost, tip, or warning
SKIP greetings, subscribe asks, outros, sponsor reads, and travel filler."""

    const val PODCAST_VIRALITY_CRITERIA = """This transcript is a PODCAST, INTERVIEW or DEBATE: two or more people in a long conversation, with no speaker labels.
Virality signals to prioritize (ranked by impact):
1. OPINION BOMBS
2. REVELATIONS & CONFESSIONS
3. DISAGREEMENT — pushback and heated back-and-forth
4. STORY PEAKS
5. BANTER that gets a real laugh
6. QUOTABLE ONE-LINERS
7. PRACTICAL VALUE
Open on the most arresting sentence of the answer, not the question, unless the question is the hook. SKIP intros, bios, ad reads, and housekeeping."""

    const val TUTORIAL_VIRALITY_CRITERIA = """This transcript is a TUTORIAL or EXPLAINER. Hand over ONE complete, useful thing.
Virality signals to prioritize (ranked by impact):
1. THE MISTAKE and the fix for it
2. ONE COMPLETE TIP — trick, shortcut, or setting that works on its own
3. SURPRISING RESULT — before/after
4. COUNTER-INTUITIVE CLAIM backed up in the clip
5. THE WHY — short explanation that makes something click
6. QUOTABLE RULE
SKIP setup, installs, "link in description", sponsor reads, and recaps."""

    const val SPORTS_VIRALITY_CRITERIA = """This transcript is SPORTS: a fight, match, race or game.
Virality signals to prioritize (ranked by impact):
1. THE DECISIVE MOMENT — knockout, submission, goal, game-winner, crash or upset
2. THE TURNAROUND — comeback, reversal
3. SKILL NOBODY EXPECTED
4. RAW EMOTION AFTER
5. CONTROVERSY
6. THE CALL — quotable commentator line
SKIP stoppages, replays of already-included moments, ad breaks, studio analysis, and pre-fight hype."""

    const val COLD_OPEN_RULES = """HOW A CLIP MUST START:
- START ON THE HOOK, NOT THE RUN-UP. start_time goes on the first word of the most arresting line.
- NO SETUP FIRST. Cut throat-clears, "so", "okay so basically", menus, walking, and silence.
- AT MOST ~1 SECOND OF RUNWAY, only when the payoff is a sound (laugh, scream, gasp).
- THE FIRST LINE MUST WORK ALONE as a stranger who has never seen this video.
- END ON THE PUNCH just after the payoff, never trailing into dead air or "anyway"."""

    const val STRANGER_TEST = """THE STRANGER TEST:
- In the first three seconds, can a stranger tell what is going on?
- Is there something to SEE, not only something to hear?
- Would they send it to a friend, or watch it twice?
Returning fewer clips beats returning ones that fail this."""

    const val DEFAULT_DURATION_RULE =
        "Duration: TARGET 18-35 seconds. Drop to 10-17s for a single perfect line. Go past 40s only when the payoff genuinely needs the room, and NEVER exceed 60 seconds."

    const val CHAT_NOTE =
        "Live chat replay markers appear as >>> CHAT SPIKE: Nx its usual pace <<<. Chat reacts 2-12s AFTER the moment, so the cause is just before the marker."

    const val SCENE_NOTE =
        "Visual scene change markers appear as >>> SCENE CUT at Xs <<<. Prefer starting and ending clips cleanly near real scene cuts and picking visually dynamic moments."

    fun criteriaForKind(contentType: String): String = when (contentType.lowercase()) {
        "gaming_stream", "stream" -> STREAM_VIRALITY_CRITERIA
        "vlog" -> VLOG_VIRALITY_CRITERIA
        "podcast", "interview", "debate" -> PODCAST_VIRALITY_CRITERIA
        "tutorial", "lecture" -> TUTORIAL_VIRALITY_CRITERIA
        "sports" -> SPORTS_VIRALITY_CRITERIA
        else -> VIRALITY_CRITERIA
    }

    fun buildHighlightSystemPrompt(
        contentType: String,
        density: String,
        numClipsInstruction: String,
        durationRule: String = DEFAULT_DURATION_RULE,
        userBrief: String = "",
        includeChatNote: Boolean = false,
        includeSceneNote: Boolean = false
    ): String {
        val criteria = criteriaForKind(contentType)
        val briefBlock = if (userBrief.isNotBlank()) "User request: $userBrief\n" else ""
        val chatBlock = if (includeChatNote) "\n$CHAT_NOTE\n" else ""
        val sceneBlock = if (includeSceneNote) "\n$SCENE_NOTE\n" else ""
        return """You are an elite short-form video editor who has studied thousands of viral clips on TikTok, Instagram Reels, and YouTube Shorts.

$criteria
$COLD_OPEN_RULES
$STRANGER_TEST
$chatBlock$sceneBlock
Content type: $contentType | Density: $density
${briefBlock}Your task: identify the most viral-worthy highlights from the transcript.

Rules:
- $durationRule
- Never cut mid-sentence or mid-thought — each clip must feel complete and self-contained
- Clips must not overlap significantly with each other
- $numClipsInstruction
- "first_line" is the exact transcript sentence the clip opens on, copied verbatim from the transcript.
- "hook_sentence" is that same opening line.
- Score each clip TWICE, 0-100, independently. USE THE WHOLE SCALE (90-100 once or twice, 70-89 strong, 50-69 ordinary, 30-49 weak, 0-29 flat).
  - "score" — viral potential of the moment as a whole
  - "hook_score" — how hard "first_line" ALONE stops a scroll
- Explain in one sentence why this clip is viral ("virality_reason").
- "on_screen": what a viewer should SEE at the payoff, in plain words ("" when purely spoken).

Respond ONLY with valid JSON (no markdown, no explanation):
{"highlights":[{"title":"string","start_time":0.0,"end_time":25.0,"score":75,"hook_score":80,"first_line":"string","hook_sentence":"string","virality_reason":"string","on_screen":"string","ask":0}]}"""
    }

    fun buildLayoutPrompt(userPrompt: String, defaultClips: Int, fontsList: String): String =
        """Someone typed this into ClipMint, an app that cuts a long video into vertical Shorts. Work out what they meant and turn it into settings.
Return ONE JSON object. Include a field only when what they typed says something about it.
- "num_clips": 1-100
- "clip_seconds": [min, max] between 5 and 240
- "content_kind": "stream" | "vlog" | "podcast" | "tutorial" | "sports" | "other"
- "aspect_ratio": "9:16" | "4:5" | "1:1" | "16:9"
- "layout": "stacked" | "facetrack" | "center"
- "captions": "off" | "bold" | "punch" | "clean" | "comic"
- "caption_font": $fontsList
- "caption_color": RRGGBB
- "caption_text_color": RRGGBB
- "caption_position": "top" | "middle" | "bottom"
- "caption_size": "s" | "m" | "l" | "xl"
- "cut_pauses", "punch_ins", "emoji", "broll", "music", "sfx", "reactions", "title_on_screen", "hook_line": true | false
- "reply": ALWAYS include this. One short friendly sentence in the user's language saying what you will make (default $defaultClips clips if unspecified).
Respond with ONLY the JSON object. No markdown, no explanation.

What they typed:
$userPrompt"""

    fun buildBoostPrompt(
        clipTitle: String,
        transcriptSnippet: String,
        viralityReason: String
    ): String =
        """You are a viral short-form packaging expert for YouTube Shorts, Instagram Reels, and TikTok.
Given this clip, create upload-ready titles, captions, descriptions, hashtags, and tags in the SAME language as the transcript.

Clip title: $clipTitle
Why it works: $viralityReason
Transcript snippet:
${transcriptSnippet.take(1800)}

Return ONLY valid JSON (no markdown, no explanation):
{
  "subject": "3-6 word topic summary",
  "youtube": {
    "title": "punchy Shorts title under 70 chars",
    "alt_titles": ["curiosity title", "bold claim title"],
    "description": "2-3 short engaging sentences ending with a CTA",
    "hashtags": ["#shorts", "#viral", "#topic"],
    "tags": ["keyword1", "keyword2", "keyword3", "keyword4", "keyword5"],
    "pinned_comment": "question that sparks replies",
    "best_time_hint": "Weekday evening 6-9 PM local"
  },
  "reels": {
    "title": "cover text hook (3-5 words)",
    "alt_titles": ["alt hook 1", "alt hook 2"],
    "description": "Instagram Reels caption with short line breaks and save/share CTA",
    "hashtags": ["#reels", "#explore", "#topic"],
    "tags": ["topic", "creator"],
    "pinned_comment": "short engagement prompt",
    "best_time_hint": "Midday 12-2 PM or 7-9 PM local"
  },
  "tiktok": {
    "title": "on-screen TikTok hook (3-6 words)",
    "alt_titles": ["alt hook 1", "alt hook 2"],
    "description": "casual TikTok caption under 150 chars",
    "hashtags": ["#fyp", "#tiktok", "#topic"],
    "tags": ["topic", "viral"],
    "pinned_comment": "spicy debate question",
    "best_time_hint": "Evening 6-10 PM local"
  }
}"""
}
