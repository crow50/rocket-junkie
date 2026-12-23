package app.rocketjunkie.telemetry

/** The crash-reports switch: whether it is on, and what flipping it does. */
class ErrorReportsOption(val enabled: Boolean, val onChange: (Boolean) -> Unit)
