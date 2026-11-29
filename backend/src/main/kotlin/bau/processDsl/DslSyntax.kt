package bau.processDsl

internal val identifier = Regex("[A-Za-z_][A-Za-z0-9_-]*")
internal val variable = Regex("\\x24\\{([A-Za-z_][A-Za-z0-9_-]*)}")
