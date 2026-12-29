package com.nexcontrol.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.Instant

/**
 * A routine: WHEN any trigger fires, IF the conditions hold (all or any), THEN run the actions in order.
 * The definition is serialisable so new trigger/condition/action types only need a new subclass and an
 * executor; storage and backup formats pick them up automatically.
 */
data class Routine(
    val id: RoutineId,
    val name: String,
    val enabled: Boolean = true,
    val favorite: Boolean = false,
    val definition: RoutineDefinition,
    val createdAt: Instant,
    val updatedAt: Instant,
    val lastRun: RoutineRun? = null,
)

@Serializable
data class RoutineDefinition(
    val triggers: List<RoutineTrigger>,
    val conditions: List<RoutineCondition> = emptyList(),
    val conditionMode: ConditionMode = ConditionMode.ALL,
    val actions: List<RoutineAction>,
    /** Minimum time between two automatic runs; protects against flapping sensors. */
    val cooldownSeconds: Int = DEFAULT_COOLDOWN_SECONDS,
) {
    companion object { const val DEFAULT_COOLDOWN_SECONDS = 60 }
}

enum class ConditionMode { ALL, ANY }

enum class Comparator(val symbol: String) {
    GREATER_THAN(">"),
    GREATER_OR_EQUAL("≥"),
    LESS_THAN("<"),
    LESS_OR_EQUAL("≤"),
    EQUAL("="),
    NOT_EQUAL("≠"),
    ;

    fun test(left: Double, right: Double): Boolean = when (this) {
        GREATER_THAN -> left > right
        GREATER_OR_EQUAL -> left >= right
        LESS_THAN -> left < right
        LESS_OR_EQUAL -> left <= right
        EQUAL -> left == right
        NOT_EQUAL -> left != right
    }
}

/** Minutes since midnight; avoids java.time serialisation quirks and keeps definitions portable. */
@Serializable
@JvmInline
value class MinuteOfDay(val value: Int) : Comparable<MinuteOfDay> {
    init {
        require(value in 0 until MINUTES_PER_DAY) { "Minute of day out of range: $value" }
    }

    val hour: Int get() = value / MINUTES_PER_HOUR
    val minute: Int get() = value % MINUTES_PER_HOUR
    override fun compareTo(other: MinuteOfDay) = value.compareTo(other.value)
    override fun toString() = "%02d:%02d".format(hour, minute)

    companion object {
        const val MINUTES_PER_HOUR = 60
        const val MINUTES_PER_DAY = 24 * MINUTES_PER_HOUR
        fun of(hour: Int, minute: Int) = MinuteOfDay(hour * MINUTES_PER_HOUR + minute)
    }
}

@Serializable
sealed interface RoutineTrigger {
    @Serializable
    @SerialName("manual")
    data object Manual : RoutineTrigger

    /** At a time of day on selected days (all days when [days] is empty). */
    @Serializable
    @SerialName("time")
    data class TimeOfDay(val time: MinuteOfDay, val days: Set<DayOfWeek> = emptySet()) : RoutineTrigger

    /** Every N minutes. Android limits background periodic work to ≥ 15 minutes. */
    @Serializable
    @SerialName("interval")
    data class Interval(val minutes: Int) : RoutineTrigger {
        init { require(minutes > 0) { "Interval must be positive" } }
    }

    /** Fires when a device capability changes to [value]. */
    @Serializable
    @SerialName("device-state")
    data class DeviceStateChanged(
        val deviceId: DeviceId,
        val capabilityId: String,
        val value: CapabilityValue,
    ) : RoutineTrigger

    /** Fires when a numeric reading crosses into the [comparator] [threshold] range (edge triggered). */
    @Serializable
    @SerialName("sensor-threshold")
    data class SensorThreshold(
        val deviceId: DeviceId,
        val capabilityId: String,
        val comparator: Comparator,
        val threshold: Double,
    ) : RoutineTrigger

    /** Fires when a message arrives on [topicFilter] (MQTT wildcards allowed) through [hubConnectionId]. */
    @Serializable
    @SerialName("mqtt")
    data class MqttMessage(
        val hubConnectionId: ConnectionId,
        val topicFilter: String,
        /** Optional exact payload match; null matches any payload. */
        val payloadEquals: String? = null,
    ) : RoutineTrigger

    /**
     * Polls [url] and fires when the response matches. Android apps cannot reliably host an inbound
     * webhook server in the background, so HTTP events are observed by polling instead.
     */
    @Serializable
    @SerialName("http-poll")
    data class HttpPoll(
        val url: String,
        val intervalMinutes: Int,
        val expectStatus: Int? = null,
        val bodyContains: String? = null,
        val allowCleartext: Boolean = false,
    ) : RoutineTrigger
}

@Serializable
sealed interface RoutineCondition {
    /** True between [start] and [end]; windows that cross midnight are supported. */
    @Serializable
    @SerialName("time-window")
    data class TimeWindow(val start: MinuteOfDay, val end: MinuteOfDay) : RoutineCondition

    @Serializable
    @SerialName("days")
    data class DaysOfWeek(val days: Set<DayOfWeek>) : RoutineCondition

    @Serializable
    @SerialName("device-state")
    data class DeviceStateIs(
        val deviceId: DeviceId,
        val capabilityId: String,
        val value: CapabilityValue,
    ) : RoutineCondition

    @Serializable
    @SerialName("numeric")
    data class NumericThreshold(
        val deviceId: DeviceId,
        val capabilityId: String,
        val comparator: Comparator,
        val threshold: Double,
    ) : RoutineCondition

    @Serializable
    @SerialName("online")
    data class DeviceOnline(val deviceId: DeviceId, val online: Boolean = true) : RoutineCondition
}

@Serializable
sealed interface RoutineAction {
    /** Covers on/off, brightness, colour, fan speed — anything a capability accepts. */
    @Serializable
    @SerialName("device")
    data class DeviceCommandAction(
        val deviceId: DeviceId,
        val capabilityId: String,
        val value: CapabilityValue,
    ) : RoutineAction

    @Serializable
    @SerialName("http")
    data class HttpRequest(
        val request: HttpRequestTemplate,
        /** Optional bearer token from the vault. */
        val tokenCredentialId: CredentialId? = null,
        val allowCleartext: Boolean = false,
    ) : RoutineAction

    @Serializable
    @SerialName("mqtt-publish")
    data class MqttPublish(
        val hubConnectionId: ConnectionId,
        val topic: String,
        val payload: String,
        val qos: Int = 0,
        val retain: Boolean = false,
    ) : RoutineAction

    /** Runs a saved snippet on a saved SSH connection (non-interactive exec channel). */
    @Serializable
    @SerialName("ssh-command")
    data class RunSshCommand(val connectionId: ConnectionId, val snippetId: SnippetId) : RoutineAction

    @Serializable
    @SerialName("notify")
    data class Notify(val title: String, val message: String) : RoutineAction

    @Serializable
    @SerialName("delay")
    data class Delay(val seconds: Int) : RoutineAction {
        init { require(seconds in 1..MAX_DELAY_SECONDS) { "Delay must be 1..$MAX_DELAY_SECONDS seconds" } }

        companion object { const val MAX_DELAY_SECONDS = 600 }
    }
}

enum class RoutineRunOutcome { SUCCESS, PARTIAL_FAILURE, FAILURE, SKIPPED_CONDITIONS }

data class RoutineRun(
    val startedAt: Instant,
    val finishedAt: Instant,
    val outcome: RoutineRunOutcome,
    val trigger: String,
    /** One line per action; already sanitised for display. */
    val log: List<String>,
)
