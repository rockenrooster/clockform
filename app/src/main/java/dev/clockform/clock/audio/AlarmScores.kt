package dev.clockform.clock.audio

import dev.clockform.clock.core.AlarmTone

/** Struck-instrument families for the alarm bell pool (mode ratio / amplitude / decay tables). */
internal enum class BellKind(val ratios: FloatArray, val amps: FloatArray, val t60: FloatArray) {
    CELESTA(floatArrayOf(1f, 1.0009f, 2f, 2.76f, 5.40f), floatArrayOf(1f, 0.35f, 0.08f, 0.2f, 0.09f), floatArrayOf(1f, 0.95f, 0.5f, 0.13f, 0.06f)),
    MUSIC_BOX(floatArrayOf(1f, 1.0013f, 2f, 6.27f), floatArrayOf(1f, 0.3f, 0.05f, 0.22f), floatArrayOf(1f, 0.9f, 0.4f, 0.09f)),
    BELL(floatArrayOf(0.5f, 0.5946f, 1f, 1.0016f, 1.335f, 2f), floatArrayOf(0.5f, 0.4f, 1f, 0.45f, 0.22f, 0.09f), floatArrayOf(1.6f, 1.3f, 1f, 0.95f, 0.5f, 0.2f)),
    GLASS(floatArrayOf(1f, 1.0021f, 2.61f, 4.83f), floatArrayOf(1f, 0.7f, 0.3f, 0.12f), floatArrayOf(1f, 0.95f, 0.6f, 0.35f)),
    MARIMBA(floatArrayOf(1f, 3.93f, 9.2f), floatArrayOf(1f, 0.22f, 0.05f), floatArrayOf(1f, 0.25f, 0.08f));

    /** Fundamental T60 in seconds for frequency [f]. */
    fun baseDecay(f: Float): Float = when (this) {
        CELESTA -> (3.4f - f / 700f).coerceIn(0.7f, 3f)
        MUSIC_BOX -> (2.6f - (f - 500f) / 900f).coerceIn(0.7f, 2.8f)
        BELL -> (3.2f * kotlin.math.sqrt(440f / f)).coerceIn(1.2f, 6f)
        GLASS -> 2.6f
        MARIMBA -> (0.9f * (440f / f).let { kotlin.math.sqrt(it) }).coerceIn(0.35f, 1.6f)
    }
}

internal enum class PadKind { SOFT, SAW }
internal enum class Atmos { AIR_BIRDS, SHIMMER, OCEAN, RAIN, ROOM, BREEZE, FIRE }

/** Drum hits per 16th step for one bar (0 = none, else velocity 0..1). */
internal class DrumPattern(
    val kick: FloatArray = FloatArray(16),
    val snare: FloatArray = FloatArray(16),
    val hat: FloatArray = FloatArray(16),
    val shaker: FloatArray = FloatArray(16),
    val tick: FloatArray = FloatArray(16),
)

/** A composed alarm piece: progression, melody, counter-line, arpeggio, instruments, rhythm and atmosphere. */
internal class Score(
    val bpm: Float,
    val chords: Array<IntArray>,
    val bass: IntArray,
    melody: String,
    counter: String?,
    val arp: IntArray,
    /** 16th steps per arp note (1 = 16ths, 2 = 8ths). */
    val arpRate: Int,
    val arpShift: Int,
    val melodyKind: BellKind,
    val arpKind: BellKind?,
    val counterKind: BellKind,
    /** Bass voice: null = pluck bass, else a bell toll on the downbeat. */
    val bassBell: BellKind?,
    val pad: PadKind,
    val pluckArp: Boolean,
    val pluckLead: Boolean,
    val drums: DrumPattern,
    val atmos: Atmos,
    val reverbSize: Float,
    val reverbDecay: Float,
    val reverbDamp: Float,
    val echo: Boolean,
    /** Pitch of the metallic tick voice (1 = escapement; lower = heavier hammer tap). */
    val tickPitch: Float = 1f,
) {
    val bars = chords.size
    val steps = bars * 16
    /** Per step of the progression: MIDI note (or -1) and length in steps. */
    val melNote = IntArray(steps) { -1 }
    val melLen = IntArray(steps)
    val ctrNote = IntArray(steps) { -1 }
    val ctrLen = IntArray(steps)

    init {
        parse(melody, melNote, melLen)
        if (counter != null) parse(counter, ctrNote, ctrLen)
    }

    private fun parse(src: String, notes: IntArray, lens: IntArray) {
        var pos = 0
        for (tok in src.split(' ', '|', '\n').filter { it.isNotBlank() }) {
            val (name, len) = tok.split(':').let { it[0] to it.getOrElse(1) { "4" }.toInt() }
            if (pos >= notes.size) break
            if (name != "r") { notes[pos] = noteNumber(name); lens[pos] = len }
            pos += len
        }
    }

    private fun noteNumber(name: String): Int {
        val letter = when (name[0].uppercaseChar()) {
            'C' -> 0; 'D' -> 2; 'E' -> 4; 'F' -> 5; 'G' -> 7; 'A' -> 9; 'B' -> 11; else -> 0
        }
        var i = 1
        var acc = 0
        while (i < name.length && (name[i] == '#' || name[i] == 'b')) { acc += if (name[i] == '#') 1 else -1; i++ }
        val octave = name.substring(i).toIntOrNull() ?: 4
        return 12 * (octave + 1) + letter + acc
    }
}

internal object Scores {
    private fun steps(vararg hits: Pair<Int, Float>): FloatArray = FloatArray(16).also { a -> for ((s, v) in hits) a[s] = v }

    fun of(tone: AlarmTone): Score = when (tone) {
        // Warm pads and a celesta arpeggio in F major, birds arriving with the light.
        AlarmTone.DAWN -> Score(
            bpm = 72f,
            chords = arrayOf(
                intArrayOf(53, 57, 60, 64, 67), intArrayOf(57, 60, 64, 67), intArrayOf(58, 62, 65, 69), intArrayOf(55, 60, 62, 65),
                intArrayOf(53, 57, 60, 64, 67), intArrayOf(53, 57, 60, 64), intArrayOf(57, 60, 62, 65), intArrayOf(55, 60, 65, 67),
            ),
            bass = intArrayOf(41, 45, 46, 48, 41, 38, 46, 48),
            melody = "A5:4 C6:4 G5:8 | E5:4 G5:4 A5:4 C6:4 | D6:6 C6:2 A5:8 | G5:12 r:4 | " +
                "A5:4 C6:4 F6:8 | E6:4 D6:4 C6:4 A5:4 | C6:6 D6:2 F5:8 | G5:16",
            counter = "F5:16 E5:16 D5:16 E5:16 F5:16 F5:16 D5:16 E5:16",
            arp = intArrayOf(0, 1, 2, 3, 2, 1, 3, 2), arpRate = 2, arpShift = 12,
            melodyKind = BellKind.CELESTA, arpKind = BellKind.CELESTA, counterKind = BellKind.GLASS, bassBell = null,
            pad = PadKind.SOFT, pluckArp = false, pluckLead = false,
            drums = DrumPattern(
                kick = steps(0 to 0.6f, 8 to 0.45f),
                shaker = steps(2 to 0.3f, 6 to 0.35f, 10 to 0.3f, 14 to 0.35f, 4 to 0.15f, 12 to 0.15f),
            ),
            atmos = Atmos.AIR_BIRDS, reverbSize = 1.8f, reverbDecay = 3.5f, reverbDamp = 5000f, echo = false,
        )

        // Bright A Lydian, a celesta in orbit (16th arpeggio) under a glass melody, dotted echoes.
        AlarmTone.CELESTA -> Score(
            bpm = 96f,
            chords = arrayOf(
                intArrayOf(57, 61, 64, 68, 71), intArrayOf(54, 57, 61, 64, 68), intArrayOf(57, 61, 64, 66, 68), intArrayOf(56, 59, 64, 66, 69),
                intArrayOf(57, 61, 64, 68, 71), intArrayOf(56, 59, 64, 68), intArrayOf(57, 61, 62, 66), intArrayOf(56, 59, 64, 68),
            ),
            bass = intArrayOf(45, 42, 38, 40, 45, 49, 38, 40),
            melody = "E6:6 C#6:2 B5:4 A5:4 | C#6:8 B5:4 G#5:4 | A5:6 F#5:2 E5:8 | F#5:4 G#5:4 B5:8 | " +
                "E6:6 F#6:2 E6:4 C#6:4 | B5:8 G#5:8 | F#5:4 A5:4 C#6:4 D6:4 | B5:16",
            counter = "A4:16 A4:16 F#4:16 E4:16 A4:16 G#4:16 F#4:16 G#4:16",
            arp = intArrayOf(0, 2, 4, 1, 3, 0, 2, 4), arpRate = 1, arpShift = 12,
            melodyKind = BellKind.GLASS, arpKind = BellKind.CELESTA, counterKind = BellKind.CELESTA, bassBell = null,
            pad = PadKind.SOFT, pluckArp = false, pluckLead = false,
            drums = DrumPattern(
                kick = steps(0 to 0.6f, 8 to 0.5f),
                hat = steps(2 to 0.3f, 6 to 0.3f, 10 to 0.3f, 14 to 0.35f),
                shaker = steps(1 to 0.12f, 3 to 0.15f, 5 to 0.12f, 7 to 0.15f, 9 to 0.12f, 11 to 0.15f, 13 to 0.12f, 15 to 0.15f),
            ),
            atmos = Atmos.SHIMMER, reverbSize = 2f, reverbDecay = 4f, reverbDamp = 6500f, echo = true,
        )

        // Slow Eb major bells over ocean swells, a heartbeat pulse arriving late.
        AlarmTone.TIDE -> Score(
            bpm = 64f,
            chords = arrayOf(
                intArrayOf(51, 55, 58, 62), intArrayOf(55, 58, 62, 63), intArrayOf(56, 60, 63, 67), intArrayOf(53, 58, 60, 65),
                intArrayOf(55, 58, 62, 63), intArrayOf(56, 60, 63, 67), intArrayOf(55, 58, 60, 63), intArrayOf(53, 58, 62, 65),
            ),
            bass = intArrayOf(39, 36, 44, 46, 43, 41, 44, 46),
            melody = "G5:8 Bb5:8 | D6:12 C6:4 | Eb6:8 C6:4 Bb5:4 | C6:16 | G5:8 Bb5:4 Eb6:4 | D6:8 C6:8 | Bb5:8 G5:4 Ab5:4 | F5:16",
            counter = "Bb4:16 G4:16 Eb5:16 D5:16 D5:16 C5:16 C5:16 D5:16",
            arp = intArrayOf(0, 1, 2, 3, 2, 1, 0, 2), arpRate = 2, arpShift = 12,
            melodyKind = BellKind.BELL, arpKind = BellKind.MARIMBA, counterKind = BellKind.GLASS, bassBell = null,
            pad = PadKind.SOFT, pluckArp = false, pluckLead = false,
            drums = DrumPattern(kick = steps(0 to 0.55f, 3 to 0.35f, 8 to 0.45f, 11 to 0.3f)),
            atmos = Atmos.OCEAN, reverbSize = 2.2f, reverbDecay = 5f, reverbDamp = 4000f, echo = false,
        )

        // Synthwave in A minor: pulsing bass, 16th plucks through ping-pong echo, a lead, gated drums, rain.
        AlarmTone.NEON -> Score(
            bpm = 100f,
            chords = arrayOf(
                intArrayOf(57, 60, 64, 69), intArrayOf(53, 57, 60, 65), intArrayOf(55, 60, 64, 67), intArrayOf(55, 59, 62, 67),
                intArrayOf(57, 60, 64, 69), intArrayOf(53, 57, 60, 65), intArrayOf(55, 60, 64, 67), intArrayOf(56, 59, 64, 68),
            ),
            bass = intArrayOf(45, 41, 48, 43, 45, 41, 48, 40),
            melody = "E5:6 D5:2 C5:4 E5:4 | F5:6 E5:2 C5:8 | G5:6 E5:2 C5:4 D5:4 | D5:12 B4:4 | " +
                "A5:6 G5:2 E5:4 A5:4 | C6:6 B5:2 A5:8 | G5:6 E5:2 C5:4 E5:4 | G#5:8 B5:4 E5:4",
            counter = null,
            arp = intArrayOf(0, 1, 2, 3, 2, 1, 2, 3), arpRate = 1, arpShift = 12,
            melodyKind = BellKind.GLASS, arpKind = null, counterKind = BellKind.GLASS, bassBell = null,
            pad = PadKind.SAW, pluckArp = true, pluckLead = true,
            drums = DrumPattern(
                kick = steps(0 to 0.9f, 4 to 0.8f, 8 to 0.9f, 12 to 0.8f),
                snare = steps(4 to 0.8f, 12 to 0.85f),
                hat = steps(2 to 0.45f, 6 to 0.45f, 10 to 0.45f, 14 to 0.5f, 15 to 0.2f),
            ),
            atmos = Atmos.RAIN, reverbSize = 1.6f, reverbDecay = 2.6f, reverbDamp = 5500f, echo = true,
        )

        // Music box quoting the Westminster changes, carillon tolls, an escapement ticking from the first second.
        AlarmTone.HOROLOGY -> Score(
            bpm = 84f,
            chords = arrayOf(
                intArrayOf(52, 56, 59, 64), intArrayOf(52, 56, 61, 64), intArrayOf(52, 57, 61, 64), intArrayOf(51, 54, 59, 63),
                intArrayOf(52, 56, 59, 64), intArrayOf(57, 61, 64, 69), intArrayOf(54, 57, 61, 64), intArrayOf(52, 54, 59, 64),
            ),
            bass = intArrayOf(52, 49, 45, 47, 44, 45, 42, 47),
            melody = "G#5:4 F#5:4 E5:4 B4:4 | E5:4 G#5:4 F#5:4 B4:4 | E5:4 F#5:4 G#5:4 E5:4 | G#5:4 E5:4 F#5:4 B4:4 | " +
                "B5:6 G#5:2 E6:8 | C#6:6 B5:2 A5:8 | A5:4 C#6:4 B5:4 A5:4 | F#5:12 D#5:4",
            counter = "E5:16 E5:16 E5:16 D#5:16 E5:16 E5:16 C#5:16 D#5:16",
            arp = intArrayOf(0, 2, 1, 3, 2, 1, 3, 2), arpRate = 2, arpShift = 12,
            melodyKind = BellKind.MUSIC_BOX, arpKind = BellKind.CELESTA, counterKind = BellKind.CELESTA, bassBell = BellKind.BELL,
            pad = PadKind.SOFT, pluckArp = false, pluckLead = false,
            drums = DrumPattern(
                tick = steps(0 to 1f, 2 to 0.7f, 4 to 0.9f, 6 to 0.7f, 8 to 1f, 10 to 0.7f, 12 to 0.9f, 14 to 0.7f),
                kick = steps(0 to 0.45f, 8 to 0.35f),
            ),
            atmos = Atmos.ROOM, reverbSize = 1.5f, reverbDecay = 3f, reverbDamp = 4800f, echo = false,
        )

        // Glass harmonics in B major: a glass melody over washing glass arpeggios, bright air and crystal dust.
        AlarmTone.GLASS -> Score(
            bpm = 80f,
            chords = arrayOf(
                intArrayOf(59, 63, 66, 70, 73), intArrayOf(56, 59, 63, 66, 70), intArrayOf(56, 63, 66, 70), intArrayOf(59, 61, 66, 68),
                intArrayOf(59, 63, 66, 70, 73), intArrayOf(56, 59, 63, 64, 68), intArrayOf(56, 59, 63, 68), intArrayOf(58, 61, 66, 70),
            ),
            bass = intArrayOf(47, 44, 40, 42, 51, 49, 40, 42),
            melody = "F#6:6 D#6:2 C#6:4 B5:4 | D#6:8 C#6:4 A#5:4 | B5:6 G#5:2 F#5:8 | G#5:4 A#5:4 C#6:8 | " +
                "F#6:6 G#6:2 F#6:4 D#6:4 | C#6:8 E6:4 D#6:4 | B5:4 D#6:4 G#6:4 F#6:4 | A#5:16",
            counter = "D#5:16 D#5:16 B4:16 C#5:16 D#5:16 E5:16 D#5:16 C#5:16",
            arp = intArrayOf(0, 2, 4, 1, 3, 2, 4, 3), arpRate = 2, arpShift = 12,
            melodyKind = BellKind.GLASS, arpKind = BellKind.GLASS, counterKind = BellKind.CELESTA, bassBell = null,
            pad = PadKind.SOFT, pluckArp = false, pluckLead = false,
            drums = DrumPattern(
                kick = steps(0 to 0.4f, 10 to 0.25f),
                hat = steps(4 to 0.2f, 12 to 0.25f),
                shaker = steps(2 to 0.15f, 6 to 0.18f, 10 to 0.15f, 14 to 0.18f),
            ),
            atmos = Atmos.BREEZE, reverbSize = 2f, reverbDecay = 4.5f, reverbDamp = 9000f, echo = true,
        )

        // Ember Rise, D minor: crackling embers that catch, warm bells and marimba, anvil taps as the fire grows.
        AlarmTone.EMBER -> Score(
            bpm = 70f,
            chords = arrayOf(
                intArrayOf(50, 53, 57, 60, 64), intArrayOf(53, 57, 58, 62), intArrayOf(55, 58, 62, 65, 69), intArrayOf(52, 55, 57, 62),
                intArrayOf(50, 53, 57, 60, 64), intArrayOf(53, 57, 60, 64), intArrayOf(52, 55, 60, 62), intArrayOf(49, 52, 57, 61),
            ),
            bass = intArrayOf(38, 46, 43, 45, 38, 41, 48, 45),
            melody = "A5:6 F5:2 E5:4 D5:4 | F5:8 D5:4 A4:4 | Bb5:6 A5:2 G5:4 F5:4 | E5:12 r:4 | " +
                "A5:6 C6:2 D6:4 E6:4 | F6:8 E6:4 C6:4 | D6:6 C6:2 G5:8 | C#6:8 E6:4 A5:4",
            counter = "F4:16 D4:16 D4:16 C#4:16 F4:16 A4:16 G4:16 E4:16",
            arp = intArrayOf(0, 1, 2, 3, 1, 2, 3, 2), arpRate = 2, arpShift = 12,
            melodyKind = BellKind.BELL, arpKind = BellKind.MARIMBA, counterKind = BellKind.GLASS, bassBell = null,
            pad = PadKind.SOFT, pluckArp = false, pluckLead = false,
            drums = DrumPattern(
                kick = steps(0 to 0.6f, 8 to 0.45f, 14 to 0.2f),
                tick = steps(4 to 0.5f, 12 to 0.6f),
                shaker = steps(2 to 0.12f, 6 to 0.15f, 10 to 0.12f, 14 to 0.15f),
            ),
            atmos = Atmos.FIRE, reverbSize = 1.6f, reverbDecay = 3.2f, reverbDamp = 3800f, echo = false, tickPitch = 0.45f,
        )
    }
}
