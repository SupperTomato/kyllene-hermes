package dev.hermeskotlin.core.composer3

/** An emoji to react with, its English search words, and its group. */
data class Composer3Emoji(val emoji: String, val words: String, val group: Composer3EmojiGroup)

enum class Composer3EmojiGroup { Smileys, People, Nature, Food, Activities, Travel, Objects, Symbols }

/**
 * The emoji the reaction sheet offers, by group, with words to search them by (gravol/hermex's reaction sheet idea:
 * categories and search, written afresh with a list of our own).
 */
val COMPOSER3_EMOJI: List<Composer3Emoji> by lazy {
    EMOJI_TABLE.flatMap { (group, rows) ->
        rows.trim().lines().map { it.trim() }.filter { it.isNotEmpty() }.map { line ->
            Composer3Emoji(line.substringBefore(' '), line.substringAfter(' ', "").trim(), group)
        }
    }
}

/** The emoji whose words (or the emoji itself) hold every word of [query]; all of them for a blank one. */
fun composer3EmojiSearch(query: String): List<Composer3Emoji> {
    val words = query.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
    if (words.isEmpty()) return COMPOSER3_EMOJI
    return COMPOSER3_EMOJI.filter { e -> words.all { w -> e.emoji == w || e.words.split(' ').any { it.startsWith(w) } } }
}

private val EMOJI_TABLE: List<Pair<Composer3EmojiGroup, String>> = listOf(
    Composer3EmojiGroup.Smileys to """
        😀 grin smile happy
        😃 smile happy joy
        😄 smile laugh happy
        😁 grin beam
        😆 laugh squint
        😅 sweat relief nervous
        😂 joy tears laugh lol
        🤣 rofl laugh floor
        🙂 slight smile
        🙃 upside down silly
        😉 wink
        😊 blush smile
        😇 halo innocent angel
        🥰 love hearts adore
        😍 heart eyes love
        🤩 star struck wow
        😘 kiss
        😋 yum tasty
        😛 tongue
        😜 wink tongue crazy
        🤪 zany crazy
        🤑 money
        🤗 hug
        🤭 oops giggle
        🤫 shush quiet secret
        🤔 thinking hmm
        🤐 zipper mouth secret
        🤨 raised eyebrow skeptical
        😐 neutral meh
        😑 expressionless
        😶 no mouth speechless
        😏 smirk
        😒 unamused
        🙄 eye roll
        😬 grimace awkward
        😌 relieved calm
        😔 pensive sad
        😪 sleepy
        😴 sleeping zzz tired
        😷 mask sick
        🤒 thermometer ill
        🤯 mind blown exploding
        🥳 party celebrate
        😎 cool sunglasses
        🤓 nerd geek
        🧐 monocle inspect
        😕 confused
        😟 worried
        🙁 frown sad
        😮 open mouth surprised
        😲 astonished shocked
        🥺 pleading puppy eyes
        😢 cry sad tear
        😭 sob crying
        😱 scream fear
        😖 confounded
        😞 disappointed
        😓 downcast sweat
        😩 weary tired
        😫 exhausted
        🥱 yawn bored
        😤 triumph huff
        😡 angry rage
        🤬 cursing swearing
        💀 skull dead
        💩 poop
        🤡 clown
        👻 ghost boo
        👽 alien
        🤖 robot bot
        😺 cat smile
    """,
    Composer3EmojiGroup.People to """
        👍 thumbs up yes ok like good
        👎 thumbs down no dislike bad
        👌 ok perfect
        🤌 pinched fingers
        ✌️ victory peace
        🤞 crossed fingers luck hope
        🤟 love you
        🤘 rock horns
        🤙 call me shaka
        👈 point left
        👉 point right
        👆 point up
        👇 point down
        ☝️ index up one
        👋 wave hello bye
        🤚 raised back hand
        ✋ raised hand stop high five
        🖐️ hand fingers
        🖖 vulcan
        👏 clap applause bravo
        🙌 raise hands celebrate hooray
        👐 open hands
        🤲 palms up
        🤝 handshake deal agree
        🙏 pray please thanks
        ✍️ writing
        💪 muscle strong flex
        🧠 brain smart
        👀 eyes look see
        👁️ eye
        👂 ear listen
        🗣️ speaking head talk
        🫡 salute
        🫶 heart hands
        🤷 shrug dunno
        🤦 facepalm
        🙋 raising hand question
        🙇 bow sorry
        🧑‍💻 technologist coder developer
        🕵️ detective investigate
        🏃 running run hurry
        🚶 walking
    """,
    Composer3EmojiGroup.Nature to """
        🐶 dog puppy
        🐱 cat kitten
        🐭 mouse
        🦊 fox
        🐻 bear
        🐼 panda
        🐨 koala
        🐯 tiger
        🦁 lion
        🐮 cow
        🐷 pig
        🐸 frog
        🐵 monkey
        🙈 see no evil monkey
        🙉 hear no evil
        🙊 speak no evil
        🐔 chicken
        🐧 penguin
        🐦 bird
        🦉 owl
        🦄 unicorn
        🐝 bee
        🐛 bug
        🦋 butterfly
        🐢 turtle slow
        🐍 snake python
        🐙 octopus
        🐳 whale
        🐬 dolphin
        🦈 shark
        🌵 cactus
        🌲 tree evergreen
        🌱 seedling grow sprout
        🍀 clover luck
        🍁 maple leaf autumn
        🌸 blossom flower
        🌹 rose flower
        🌻 sunflower
        🌞 sun face
        🌝 moon face
        ⭐ star
        🌟 glowing star
        ✨ sparkles magic
        ⚡ lightning zap fast
        🔥 fire hot lit
        🌈 rainbow
        ☀️ sun sunny
        ⛅ cloud sun
        🌧️ rain
        ❄️ snow cold
        🌊 wave ocean water
    """,
    Composer3EmojiGroup.Food to """
        🍎 apple
        🍌 banana
        🍇 grapes
        🍓 strawberry
        🍉 watermelon
        🍑 peach
        🍍 pineapple
        🥑 avocado
        🌶️ chili hot spicy
        🥕 carrot
        🍞 bread
        🧀 cheese
        🍕 pizza
        🍔 burger hamburger
        🍟 fries
        🌮 taco
        🍣 sushi
        🍜 noodles ramen
        🍪 cookie
        🍰 cake
        🎂 birthday cake
        🍫 chocolate
        🍿 popcorn
        ☕ coffee tea hot
        🍵 tea
        🍺 beer
        🍻 cheers beers
        🍷 wine
        🥂 toast champagne
        🥤 drink soda
    """,
    Composer3EmojiGroup.Activities to """
        🎉 party popper tada celebrate
        🎊 confetti
        🎈 balloon
        🎁 gift present
        🏆 trophy win
        🥇 gold medal first
        🥈 silver second
        🥉 bronze third
        ⚽ soccer football
        🏀 basketball
        🎾 tennis
        🎯 target bullseye direct hit
        🎮 game controller
        🎲 dice chance
        🧩 puzzle piece
        🎨 art palette
        🎬 movie clapper
        🎤 microphone sing
        🎧 headphones music
        🎵 music note
        🎸 guitar
        🏁 finish flag done
    """,
    Composer3EmojiGroup.Travel to """
        🚀 rocket launch ship fast
        ✈️ airplane flight
        🚗 car
        🚕 taxi
        🚌 bus
        🚲 bicycle bike
        🚂 train
        🚢 ship boat
        ⚓ anchor
        🗺️ map
        🧭 compass
        🏠 house home
        🏢 office building
        🏖️ beach vacation
        ⛰️ mountain
        🌍 earth globe world
        🌙 moon night
        ⏰ alarm clock
        ⌛ hourglass time
        ⏳ hourglass waiting
    """,
    Composer3EmojiGroup.Objects to """
        💡 bulb idea
        🔦 flashlight
        💻 laptop computer
        🖥️ desktop computer
        ⌨️ keyboard
        🖱️ mouse computer
        📱 phone mobile
        ☎️ telephone
        🔋 battery
        🔌 plug
        💾 floppy save
        💿 disc
        📷 camera
        🔍 search magnifier look
        🔎 search magnifier right
        🔒 lock locked secure
        🔓 unlocked
        🔑 key
        🔨 hammer
        🛠️ tools fix
        ⚙️ gear settings
        🧰 toolbox
        🧪 test tube experiment
        🔬 microscope
        📦 package box
        📫 mailbox
        ✉️ envelope mail
        📝 memo note write
        📄 page document
        📋 clipboard
        📌 pin pushpin
        📎 paperclip
        📅 calendar date
        📈 chart up growth
        📉 chart down
        📊 bar chart stats
        🗂️ dividers files
        🗑️ trash wastebasket delete
        💰 money bag
        💸 money wings spend
        💳 card credit
        🧾 receipt
        🔔 bell notification
        🔕 bell off mute
        📣 megaphone announce
        💬 speech bubble chat
        💭 thought bubble
        🗯️ anger bubble
    """,
    Composer3EmojiGroup.Symbols to """
        ❤️ red heart love
        🧡 orange heart
        💛 yellow heart
        💚 green heart
        💙 blue heart
        💜 purple heart
        🖤 black heart
        🤍 white heart
        💔 broken heart
        💯 hundred perfect
        ✅ check done yes tick
        ☑️ ballot check
        ✔️ check mark
        ❌ cross no wrong
        ❎ cross mark button
        ⭕ circle
        ⚠️ warning caution
        ⛔ no entry stop
        🚫 prohibited forbidden
        ❓ question
        ❔ white question
        ❗ exclamation important
        ‼️ double exclamation
        ⁉️ interrobang
        ➕ plus add
        ➖ minus
        ➡️ right arrow next
        ⬅️ left arrow back
        ⬆️ up arrow
        ⬇️ down arrow
        🔄 repeat refresh again
        🔁 loop repeat
        ▶️ play continue
        ⏸️ pause
        ⏹️ stop
        ⏭️ next track skip
        🆗 ok button
        🆕 new
        🆒 cool
        🆘 sos help
        ♻️ recycle
        🔴 red circle
        🟠 orange circle
        🟡 yellow circle
        🟢 green circle go
        🔵 blue circle
        🟣 purple circle
        ⚫ black circle
        ⚪ white circle
    """,
)
