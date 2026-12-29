package com.nexcontrol.protocol.terminal.suggest

/** Static description of a command used for completion. */
data class CommandSpec(
    val name: String,
    val description: String,
    val subcommands: List<CommandSpec> = emptyList(),
    val options: List<OptionSpec> = emptyList(),
)

data class OptionSpec(val flag: String, val description: String)

internal fun cmd(name: String, description: String, vararg children: Any): CommandSpec =
    CommandSpec(
        name = name,
        description = description,
        subcommands = children.filterIsInstance<CommandSpec>(),
        options = children.filterIsInstance<OptionSpec>(),
    )

internal fun opt(flag: String, description: String) = OptionSpec(flag, description)
