/*
 * Copyright (C) 2017 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.tools.metalava.cli.common

import com.android.tools.metalava.reporter.Severity
import java.text.BreakIterator
import java.util.Locale

/** Default line width when output is non-interactive or `COLUMNS` is unset/invalid. */
internal const val DEFAULT_TERMINAL_WIDTH = 120

/** Minimum clamped terminal width to preserve readable wrapping for indented blocks. */
internal const val MIN_TERMINAL_WIDTH = 40

/** Matches ANSI CSI sequences (such as SGR styling) and OSC 8 terminal hyperlinks. */
internal val ANSI_ESCAPE_REGEX =
    Regex(
        """\u001B\[[0-9;?]*[ -/]*[@-~]|\u001B]8;[^;\u001B\u0007]*;[^\u001B\u0007]*(?:\u001B\\|\u0007)"""
    )

/** Known CI environment variables whose log viewers render ANSI SGR color sequences. */
private val COLOR_CI_ENV_VARS =
    listOf(
        "APPVEYOR",
        "BUILDKITE",
        "CIRCLECI",
        "DRONE",
        "GITHUB_ACTIONS",
        "GITLAB_CI",
        "TRAVIS",
    )

/** Base `TERM` values known to support standard ANSI SGR styling. */
private val COLOR_TERMS =
    setOf(
        "alacritty",
        "ansi",
        "color",
        "cygwin",
        "foot",
        "ghostty",
        "konsole",
        "linux",
        "rxvt",
        "screen",
        "tmux",
        "vt100",
        "vt220",
        "wezterm",
    )

/** `TERM` suffixes indicating indexed or truecolor ANSI support. */
private val COLOR_TERM_SUFFIXES =
    listOf("-256color", "-256colors", "-256", "-truecolor", "-24bit", "-24bits", "-direct")

/** `TERM_PROGRAM` values known to support ANSI SGR styling. */
private val COLOR_TERM_PROGRAMS =
    setOf("apple_terminal", "ghostty", "hyper", "iterm.app", "mintty", "vscode", "wezterm")

/** `TERM_PROGRAM` values known to support OSC 8 terminal hyperlinks unconditionally. */
private val HYPERLINK_TERM_PROGRAMS = setOf("ghostty", "hyper", "vscode", "wezterm")

/** `TERM` values known to support OSC 8 terminal hyperlinks unconditionally. */
private val HYPERLINK_TERMS = setOf("alacritty", "xterm-kitty")

/** Returns this string with all ANSI CSI and OSC 8 hyperlink escape sequences removed. */
internal fun String.stripAnsiEscapes(): String =
    if ('\u001B' in this) replace(ANSI_ESCAPE_REGEX, "") else this

/**
 * Returns the number of visible grapheme clusters in this string, ignoring ANSI CSI and OSC 8
 * hyperlink escape sequences.
 */
internal fun String.visibleLength(): Int {
    val plain = stripAnsiEscapes()
    if (plain.isEmpty()) return 0
    val breaks = BreakIterator.getCharacterInstance().also { it.setText(plain) }
    var count = 0
    while (breaks.next() != BreakIterator.DONE) {
        count += 1
    }
    return count
}

enum class TerminalColor(val value: Int) {
    BLACK(0),
    RED(1),
    GREEN(2),
    YELLOW(3),
    BLUE(4),
    MAGENTA(5),
    CYAN(6),
    WHITE(7)
}

/** Composable set of ANSI SGR terminal attributes. */
internal data class TerminalStyle(
    val bold: Boolean = false,
    val dim: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val reverse: Boolean = false,
    val foreground: TerminalColor? = null,
    val background: TerminalColor? = null,
) {
    val isEmpty: Boolean
        get() =
            !bold &&
                !dim &&
                !italic &&
                !underline &&
                !reverse &&
                foreground == null &&
                background == null

    /** Returns this style overlaid with [child], keeping active flags and overriding colors. */
    fun merge(child: TerminalStyle): TerminalStyle =
        TerminalStyle(
            bold = bold || child.bold,
            dim = dim || child.dim,
            italic = italic || child.italic,
            underline = underline || child.underline,
            reverse = reverse || child.reverse,
            foreground = child.foreground ?: foreground,
            background = child.background ?: background,
        )

    companion object {
        val PLAIN = TerminalStyle()
    }
}

/**
 * Builds terminal text with properly nested [TerminalStyle] and OSC 8 hyperlink scopes, restoring
 * the enclosing style or link URL whenever an inner scope ends.
 */
internal class TerminalStyleBuilder(private val terminal: Terminal) {
    private val sb = StringBuilder()
    private val styleStack = ArrayDeque<TerminalStyle>().apply { addLast(TerminalStyle.PLAIN) }
    private var activeHyperlink: String? = null

    fun append(text: String): TerminalStyleBuilder {
        sb.append(text)
        return this
    }

    fun append(ch: Char): TerminalStyleBuilder {
        sb.append(ch)
        return this
    }

    /** Executes [block] with [style] overlaid onto the currently active style. */
    fun withStyle(
        style: TerminalStyle,
        block: TerminalStyleBuilder.() -> Unit,
    ): TerminalStyleBuilder {
        if (!terminal.supportsStyling || style.isEmpty) {
            block()
            return this
        }
        val previous = styleStack.last()
        val merged = previous.merge(style)
        if (merged == previous) {
            block()
            return this
        }
        styleStack.addLast(merged)
        sb.append(terminal.attributes(merged))
        try {
            block()
        } finally {
            styleStack.removeLast()
            sb.append(terminal.reset())
            if (!previous.isEmpty) {
                sb.append(terminal.attributes(previous))
            }
        }
        return this
    }

    /** Executes [block] wrapped in an OSC 8 hyperlink to [url] when supported by [terminal]. */
    fun withHyperlink(
        url: String,
        block: TerminalStyleBuilder.() -> Unit,
    ): TerminalStyleBuilder {
        if (!terminal.hyperlinks || !isSafeOsc8Url(url) || activeHyperlink == url) {
            block()
            return this
        }
        val previous = activeHyperlink
        activeHyperlink = url
        sb.append(osc8Sequence(url))
        try {
            block()
        } finally {
            activeHyperlink = previous
            sb.append(osc8Sequence(previous.orEmpty()))
        }
        return this
    }

    fun build(): String = sb.toString()
}

val plainTerminal: Terminal = PlainTerminal()
val stylingTerminal: Terminal = StylingTerminal()

/**
 * Creates a [Terminal] configured with explicit styling, OSC 8 hyperlink, and width settings.
 *
 * When [color] is `false`, returns a plain terminal whose [Terminal.hyperlinks] is always `false`
 * (the [hyperlinks] argument is ignored so no terminal escape sequences are emitted). [width] is
 * clamped to at least [MIN_TERMINAL_WIDTH].
 */
internal fun createTerminal(
    color: Boolean,
    hyperlinks: Boolean = false,
    width: Int = DEFAULT_TERMINAL_WIDTH,
): Terminal {
    val clampedWidth = width.coerceAtLeast(MIN_TERMINAL_WIDTH)
    return if (color) {
        if (clampedWidth == DEFAULT_TERMINAL_WIDTH && !hyperlinks) {
            stylingTerminal
        } else {
            StylingTerminal(width = clampedWidth, hyperlinks = hyperlinks)
        }
    } else {
        if (clampedWidth == DEFAULT_TERMINAL_WIDTH) {
            plainTerminal
        } else {
            PlainTerminal(width = clampedWidth)
        }
    }
}

/** JVM system property set by `metalava.sh` to reflect whether stdout (`fd 1`) is a TTY. */
internal const val STDOUT_IS_TTY_PROPERTY = "metalava.stdoutIsTty"

/**
 * Returns whether stdout is connected to an interactive terminal.
 *
 * Prefers [STDOUT_IS_TTY_PROPERTY] (populated by `metalava.sh` via `[[ -t 1 ]]`) so redirected
 * stdin does not suppress interactive detection and piped stdout never reports interactive, falling
 * back to [hasConsole] when launched directly via `java`.
 */
internal fun isStdoutInteractive(
    stdoutIsTtyProperty: String? = System.getProperty(STDOUT_IS_TTY_PROPERTY),
    hasConsole: Boolean = System.console() != null,
): Boolean =
    when (stdoutIsTtyProperty) {
        "true" -> true
        "false" -> false
        else -> hasConsole
    }

/**
 * Detects terminal styling, OSC 8 hyperlink capability, and column width from [env] and
 * [isInteractive].
 *
 * When [colorOverride] is non-null (from `--color` / `--no-color`), it overrides color detection
 * while still keeping width and hyperlink gating aligned with [isInteractive].
 */
internal fun detectTerminal(
    env: (String) -> String? = System::getenv,
    isInteractive: Boolean,
    colorOverride: Boolean? = null,
): Terminal {
    val width =
        if (isInteractive) {
            env("COLUMNS")
                ?.trim()
                ?.toIntOrNull()
                ?.takeIf { it > 0 }
                ?.coerceAtLeast(MIN_TERMINAL_WIDTH) ?: DEFAULT_TERMINAL_WIDTH
        } else {
            DEFAULT_TERMINAL_WIDTH
        }
    val forcedColor = parseForcedColor(env)
    val isCi = !env("CI").isNullOrEmpty()
    val color = colorOverride ?: forcedColor ?: detectColorFromEnv(env, isInteractive, isCi)
    val hyperlinks = color && isInteractive && !isCi && detectHyperlinksFromEnv(env)
    return createTerminal(color = color, hyperlinks = hyperlinks, width = width)
}

private fun parseForcedColor(env: (String) -> String?): Boolean? =
    when {
        env("TERM").equals("dumb", ignoreCase = true) -> false
        !env("NO_COLOR").isNullOrEmpty() -> false
        else ->
            when (env("FORCE_COLOR")?.trim()?.lowercase()) {
                "0",
                "false",
                "none" -> false
                "1",
                "2",
                "3",
                "true",
                "16color",
                "256color",
                "truecolor" -> true
                else -> null
            }
    }

private fun detectColorFromEnv(
    env: (String) -> String?,
    isInteractive: Boolean,
    isCi: Boolean,
): Boolean {
    if (!isInteractive) return false
    // Non-interactive CI stays plain unless FORCE_COLOR or --color is set so piped or captured
    // output is not polluted with escape sequences; PTY-backed CI runners with minimal TERM values
    // still get color via COLOR_CI_ENV_VARS.
    if (isCi) return COLOR_CI_ENV_VARS.any { !env(it).isNullOrEmpty() }
    if (!env("WT_SESSION").isNullOrEmpty()) return true
    if (env("TERMINAL_EMULATOR") == "JetBrains-JediTerm") return true
    if (!env("COLORTERM").isNullOrEmpty()) return true
    val termProgram = env("TERM_PROGRAM")?.lowercase()
    if (termProgram in COLOR_TERM_PROGRAMS) return true
    val term = env("TERM")?.lowercase() ?: return false
    return term.startsWith("xterm") ||
        term in COLOR_TERMS ||
        COLOR_TERM_SUFFIXES.any { term.endsWith(it) }
}

private fun detectHyperlinksFromEnv(env: (String) -> String?): Boolean {
    if (!env("WT_SESSION").isNullOrEmpty()) return true
    val termProgram = env("TERM_PROGRAM")?.lowercase()
    if (termProgram in HYPERLINK_TERM_PROGRAMS) return true
    if (termProgram == "iterm.app") {
        val major = env("TERM_PROGRAM_VERSION")?.substringBefore('.')?.toIntOrNull() ?: 0
        if (major >= 3) return true
    }
    if (env("TERM")?.lowercase() in HYPERLINK_TERMS) return true
    return (env("VTE_VERSION")?.toIntOrNull() ?: 0) >= 5000
}

private fun isSafeOsc8Url(url: String): Boolean =
    url.isNotEmpty() && url.none { it == '\u001B' || it == '\u0007' || it.isISOControl() }

internal fun osc8Sequence(url: String): String = "\u001B]8;;$url\u001B\\"

/** Returns the shared terminal foreground color for diagnostic and help [severity] labels. */
internal fun severityColor(severity: Severity): TerminalColor? =
    when (severity) {
        Severity.ERROR -> TerminalColor.RED
        Severity.WARNING,
        Severity.WARNING_ERROR_WHEN_NEW -> TerminalColor.YELLOW
        Severity.INFO -> TerminalColor.CYAN
        Severity.HIDDEN,
        Severity.INHERIT -> null
    }

/** Formats [severity] as a lowercase label styled using [severityColor] for [terminal]. */
internal fun formatSeverityLabel(severity: Severity, terminal: Terminal): String {
    val label = severity.name.lowercase(Locale.US)
    val color = severityColor(severity)
    return if (color != null) terminal.colorize(label, color) else label
}

sealed class Terminal {
    /** Target line width in visible columns. */
    open val width: Int = DEFAULT_TERMINAL_WIDTH

    /** Whether OSC 8 clickable terminal hyperlinks should be emitted. */
    open val hyperlinks: Boolean = false

    /** Whether ANSI SGR styling sequences are emitted. */
    open val supportsStyling: Boolean = false

    abstract fun attributes(
        bold: Boolean = false,
        italic: Boolean = false,
        underline: Boolean = false,
        reverse: Boolean = false,
        foreground: TerminalColor? = null,
        background: TerminalColor? = null,
        dim: Boolean = false,
    ): String

    internal fun attributes(style: TerminalStyle): String =
        attributes(
            bold = style.bold,
            italic = style.italic,
            underline = style.underline,
            reverse = style.reverse,
            foreground = style.foreground,
            background = style.background,
            dim = style.dim,
        )

    abstract fun reset(): String

    fun bold(string: String): String {
        return "${attributes(bold = true)}$string${reset()}"
    }

    internal fun dim(string: String): String {
        return "${attributes(dim = true)}$string${reset()}"
    }

    fun italic(string: String): String {
        return "${attributes(italic = true)}$string${reset()}"
    }

    fun colorize(string: String, color: TerminalColor): String {
        return "${attributes(foreground = color)}$string${reset()}"
    }

    /** Formats [string] using [style], returning [string] unchanged when unstyled or empty. */
    internal fun style(style: TerminalStyle, string: String): String =
        if (!supportsStyling || style.isEmpty || string.isEmpty()) {
            string
        } else {
            "${attributes(style)}$string${reset()}"
        }

    /** Wraps [label] in an OSC 8 hyperlink targeting [url] when [hyperlinks] is enabled. */
    internal fun hyperlink(label: String, url: String): String =
        if (hyperlinks && isSafeOsc8Url(url)) {
            "${osc8Sequence(url)}$label${osc8Sequence("")}"
        } else {
            label
        }
}

private data class PlainTerminal(
    override val width: Int = DEFAULT_TERMINAL_WIDTH,
) : Terminal() {
    override val hyperlinks: Boolean = false
    override val supportsStyling: Boolean = false

    override fun attributes(
        bold: Boolean,
        italic: Boolean,
        underline: Boolean,
        reverse: Boolean,
        foreground: TerminalColor?,
        background: TerminalColor?,
        dim: Boolean,
    ): String {
        return ""
    }

    override fun reset(): String {
        return ""
    }
}

private data class StylingTerminal(
    override val width: Int = DEFAULT_TERMINAL_WIDTH,
    override val hyperlinks: Boolean = false,
) : Terminal() {
    override val supportsStyling: Boolean = true

    override fun attributes(
        bold: Boolean,
        italic: Boolean,
        underline: Boolean,
        reverse: Boolean,
        foreground: TerminalColor?,
        background: TerminalColor?,
        dim: Boolean,
    ): String {
        val sb = StringBuilder()
        sb.append("\u001B[")
        if (foreground != null) {
            sb.append('3').append('0' + foreground.value)
        }
        if (background != null) {
            if (sb.last().isDigit()) sb.append(';')
            sb.append('4').append('0' + background.value)
        }
        if (bold) {
            if (sb.last().isDigit()) sb.append(';')
            sb.append('1')
        }
        if (dim) {
            if (sb.last().isDigit()) sb.append(';')
            sb.append('2')
        }
        if (italic) {
            if (sb.last().isDigit()) sb.append(';')
            sb.append('3')
        }
        if (underline) {
            if (sb.last().isDigit()) sb.append(';')
            sb.append('4')
        }
        if (reverse) {
            if (sb.last().isDigit()) sb.append(';')
            sb.append('7')
        }
        if (sb.last() == '[') {
            // Nothing: Reset
            sb.append('0')
        }
        sb.append("m")
        return sb.toString()
    }

    override fun reset(): String {
        return "\u001b[0m"
    }
}
