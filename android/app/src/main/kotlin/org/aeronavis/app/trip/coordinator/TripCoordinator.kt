package org.aeronavis.app.trip.coordinator

import com.aeronavis.core.fusion.measurements.GnssCandidate
import com.aeronavis.core.fusion.nominal.EnuOrigin
import com.aeronavis.core.maps.router.*
import com.aeronavis.core.navigation.guidance.*
import com.aeronavis.core.navigation.matching.*
import com.aeronavis.core.navigation.quality.QualityConfig
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.aeronavis.app.trip.estimator.*
import org.aeronavis.driving.*
import com.aeronavis.core.voice.VoiceLanguage
import com.aeronavis.core.voice.VoiceNavigationCoordinator
import com.aeronavis.core.voice.TranslationResult
import kotlin.math.cos

internal class TripMap(
    val viewport: org.aeronavis.regions.MapLibreRegionViewport,
    val places: Map<String, org.aeronavis.regions.Junction>,
    val digest: String,
    val junctions: Set<String>
)

/** A curve may have many graph vertices. Keep the original edges for progress and restrictions. */
internal data class RoadCue(val startIndex: Int, val remainingM: Double, val nextIndex: Int)

internal fun roadCues(steps: List<Maneuver>, junctions: Set<String>): List<RoadCue> {
    val result = ArrayList<RoadCue>(steps.size)
    var first = 0
    while (first < steps.size) {
        var end = first + 1
        var total = steps[first].distanceM
        while (end < steps.size && steps[end].fromNode !in junctions &&
            steps[end].toNode != steps[end - 1].fromNode &&
            steps[end].instruction == steps[first].instruction) {
            total += steps[end++].distanceM
        }
        for (i in first until end) {
            result.add(RoadCue(first, total, end))
            total -= steps[i].distanceM
        }
        first = end
    }
    return result
}

internal data class PackId(val region: String, val version: String, val digest: String)
internal enum class Stage { ACQUIRING, ROUTING, GUIDING, PAUSED, REROUTING, ARRIVED, STOPPED }
internal enum class Pause { RECOVERY, ARRIVAL_CHECK, WEAK, POSITION, AMBIGUOUS, OFF_ROUTE, NO_ROUTE, REGION }

internal data class Journey(
    val tripId: String,
    val pack: PackId,
    val stage: Stage = Stage.ACQUIRING,
    val pending: Long? = null,
    val route: RouteResult? = null,
    val instruction: String? = null,
    val translation: TranslationResult? = null,
    val reason: Pause? = null,
    val diagram: LocalDiagram,
    val lastFix: ReliableFix? = null,
    val stepIndex: Int = 0,
    val announcementIndex: Int = 0,
    val nextDistanceM: Double? = null
) {
    val lastReliableNs get() = lastFix?.atNs

    fun drivingView(nowNs: Long): DrivingView {
        val condition = when (stage) {
            Stage.ACQUIRING -> Condition.WAITING
            Stage.ROUTING -> Condition.ROUTING
            Stage.GUIDING -> Condition.GOOD
            Stage.REROUTING -> Condition.REROUTING
            Stage.ARRIVED -> Condition.ARRIVED
            Stage.STOPPED -> Condition.STOPPED
            Stage.PAUSED -> when (reason) {
                Pause.RECOVERY -> Condition.RECOVERING
                Pause.ARRIVAL_CHECK -> Condition.CONFIRMING_ARRIVAL
                Pause.WEAK -> Condition.WEAK
                Pause.AMBIGUOUS -> Condition.FORK
                Pause.OFF_ROUTE -> Condition.OFF_ROUTE
                Pause.NO_ROUTE -> Condition.NO_ROUTE
                Pause.REGION -> Condition.REGION
                Pause.POSITION, null -> Condition.LOST
            }
        }
        return DriveFrame(condition, diagram, route?.geometryNodes.orEmpty(), lastFix,
            translation?.translatedText ?: instruction, nextDistanceM).present(nowNs, QualityConfig().outageTimeoutNs)
    }
}

internal enum class Purpose { LIVE_START, REROUTE }
internal data class Ticket(val pack: PackId, val request: RouteRequest, val poseNs: Long, val purpose: Purpose)
internal data class Reply(val pack: PackId, val route: RouteResult)

internal class TripTranslation(
    val coordinator: VoiceNavigationCoordinator,
    val language: VoiceLanguage,
    private val online: () -> Boolean
) {
    fun isOnline() = try {
        online()
    } catch (_: RuntimeException) {
        false
    }
}

/** Acquired at explicit Start. The service holds this snapshot until all workers exit. */
internal data class LivePlan(
    val pack: PackId,
    val previewId: Long,
    val destination: String,
    val origin: EnuOrigin,
    val diagram: LocalDiagram,
    val candidates: (PublishedPose) -> List<RoadSegmentCandidate>,
    val accepts: (RouteRequest, RouteResult) -> Boolean,
    val calculate: suspend (Ticket) -> Reply,
    val healthy: () -> Boolean,
    val translation: TripTranslation? = null,
    val parkedAtNs: Long? = null,
    val mapRegion: TripMap? = null,
    val speakLocally: Boolean = false,
    val release: suspend () -> Unit
)

/** Called on the service control dispatcher. Only local route computation runs on a worker. */
internal class TripCoordinator(
    private val id: String,
    private val plan: LivePlan,
    private val control: CoroutineDispatcher,
    private val now: () -> Long,
    private val authorized: () -> Boolean,
    private val worker: CoroutineDispatcher = Dispatchers.Default
) {
    val mapRegion get() = plan.mapRegion
    val speakLocally get() = plan.speakLocally

    // Owned by the trip, so recreating a screen cannot repeat an accepted utterance.
    private var lastSpoken: Pair<Long, Int>? = null

    fun currentAnnouncement(key: Pair<Long, Int>): Boolean {
        val live = state.value
        return live.stage == Stage.GUIDING && live.route?.requestId == key.first &&
            live.announcementIndex == key.second && !live.instruction.isNullOrBlank() &&
            live.lastReliableNs?.let(::fresh) == true && authorized() &&
            estimator.uiPoseFlow.value.authorizesExactManeuver && (!matchedWithImu || fused())
    }

    fun canAnnounce(key: Pair<Long, Int>): Boolean {
        val spoken = lastSpoken
        if (spoken != null && key.first == spoken.first && key.second <= spoken.second) return false
        return currentAnnouncement(key)
    }

    fun playbackStarted(key: Pair<Long, Int>) {
        lastSpoken = key
    }

    private val workers = SupervisorJob()
    private val scope = CoroutineScope(workers + control)
    private val mutable = MutableStateFlow(Journey(id, plan.pack, diagram = plan.diagram))
    val state = mutable.asStateFlow()
    private val quality = QualityConfig()
    private val policy = GuidancePolicyEngine()
    private val scorer = RoadHypothesisScorer()
    private val estimator = TripEstimatorOwner(id, plan.origin)
    val motion = TripMotion(estimator, plan.origin, plan.parkedAtNs)
    fun fused() = estimator.uiPoseFlow.value.mode == EstimatorMode.FUSED_CAR && motion.mounted && motion.timingValid(now())
    fun qualityState() = estimator.uiPoseFlow.value.fixQuality
    private var matchedWithImu = false
    private var sequence = plan.previewId
    private var pending: Ticket? = null
    private var work: Job? = null
    private var translating: Job? = null
    private var cue: Cue? = null
    private data class Cue(val request: Long, val index: Int, val text: String)
    val startedAt = now()
    private var lastObservation = -1L
    // Monotonic callback watermark, including weak fixes. Does not imply a trusted pose.
    internal var lastCallbackTime = -1L
        private set
    private data class Origin(val from: String, val to: String?, val incomingFrom: String?)
    private var lastMatch: Origin? = null
    private var routeApproach: String? = null
    private var road: Origin? = null
    private var projection = 0.0
    private var approachSpeedMps: Double? = null
    private var skippedDistance = 0.0
    private var activeCues = emptyList<RoadCue>()
    private var consecutive = 0
    private var failedOrigin: Origin? = null
    private var progress = 0
    private var along = 0.0
    private var stopped = false
    private var tracked = 0.0
    private var knownNs = 0L
    private var outageNs = 0L
    private var maxBound: Double? = null
    private var lastGood: Long? = null

    data class Totals(val trackedM: Double, val unknownMs: Long, val outageMs: Long,
        val maxBoundM: Double?, val routeM: Double?, val arrived: Boolean,
        val interrupted: Boolean = false
    ) {
        val endReason get() = when {
            arrived -> "Arrived"
            interrupted -> "Interrupted"
            else -> "Stopped"
        }
    }

    private fun lostUntil(time: Long) = lastGood?.let {
        (time - it - quality.outageTimeoutNs).coerceAtLeast(0)
    } ?: 0L

    private var finalTotals: Totals? = null

    fun totals(time: Long) = finalTotals ?: Totals(tracked, (time - startedAt - knownNs).coerceAtLeast(0) / 1_000_000,
        (outageNs + lostUntil(time)) / 1_000_000, maxBound, state.value.route?.totalDistanceM?.minus(skippedDistance),
        state.value.stage == Stage.ARRIVED)

    private fun fresh(time: Long) = time >= 0 && now() - time in 0 until quality.outageTimeoutNs

    fun location(time: Long, latitude: Double, longitude: Double, accuracy: Double,
        declination: Double? = null, speed: Double? = null, course: Double? = null) {
        if (stopped || mutable.value.stage == Stage.ARRIVED || time <= lastCallbackTime) return
        if (!authorized() || time < startedAt || !fresh(time)) return pause(Pause.POSITION)
        // A future timestamp must never suppress the next real callback. But after
        // a current invalid reading, older positions cannot restore guidance.
        lastCallbackTime = time
        if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0 ||
            !accuracy.isFinite() || accuracy <= 0
        ) {
            estimator.rejectWeakFix(time, accuracy, now)
            motion.anchor(estimator.uiPoseFlow.value, null)
            return pause(Pause.POSITION)
        }
        motion.reportSpeed(speed)
        if (accuracy > quality.maxGoodAccuracyM) {
            estimator.rejectWeakFix(time, accuracy, now)
            motion.anchor(estimator.uiPoseFlow.value, null)
            return pause(if (mutable.value.lastFix == null) Pause.POSITION else Pause.WEAK)
        }
        if (!plan.healthy()) return pause(Pause.REGION)
        // Delivery can cross the outage deadline even when the samples are close together.
        // Invalidate the old cue and matching streak before counting this recovery fix.
        if (lastObservation >= 0 && !fresh(lastObservation)) pause(Pause.POSITION)
        lastObservation = time
        val owner = estimator
        val position = localPosition(plan.origin, latitude, longitude)
        if (owner.counters.acceptedGnss == 0L) {
            val diagram = plan.diagram
            val nearby = diagram.nearby(GroundPoint(position[0], position[1]), 100.0)
            val nearNode = nearby.junctions.any {
                val point = diagram.nodes.getValue(it)
                kotlin.math.hypot(point.east - position[0], point.north - position[1]) <= 100.0
            }
            if (!nearNode && nearby.roads.none { (from, to) ->
                val a = diagram.nodes.getValue(from)
                val b = diagram.nodes.getValue(to)
                val edge = projectRoad(from, to, a.east, a.north, b.east, b.north, position[0], position[1], null)
                edge != null && edge.distanceM <= 100.0
            }) return pause(Pause.AMBIGUOUS)
        }
        val candidate = GnssCandidate(time, position, accuracy, speed, course)
        val accepted = owner.counters.acceptedGnss
        val pose = synchronized(motion) {
            val observed = owner.observe(candidate, now)
            motion.anchor(observed.copy(timestampNs = time),
                declination.takeIf { owner.counters.acceptedGnss > accepted }, speed, course)
            observed
        }
        if (pose.mode == EstimatorMode.FUSED_CAR && !fused()) return pause(Pause.POSITION)
        val radius = pose.horizontalBoundM
        if (pose.sessionId != id || (!pose.authorizesExactManeuver &&
            pose.fixQuality != com.aeronavis.core.navigation.quality.FixQualityState.RECOVERY) ||
            owner.counters.acceptedGnss == accepted || radius == null || !radius.isFinite()
        ) return pause(Pause.POSITION)
        // The estimator can also cross the deadline while waiting for the sensor lock.
        if (!pose.authorizesExactManeuver && mutable.value.stage != Stage.PAUSED) pause(Pause.POSITION)
        matchedWithImu = pose.mode == EstimatorMode.FUSED_CAR
        outageNs += lostUntil(time)
        lastGood = time
        maxBound = maxOf(maxBound ?: 0.0, radius)
        val match = scorer.score(plan.candidates(pose), radius)
        val candidateRoad = match.hypotheses.singleOrNull()?.candidate
        val node = candidateRoad?.segmentId
        if (match.isAmbiguous || node == null) return pause(Pause.AMBIGUOUS)
        // Preserve an observed approach across repeated junction fixes and route retries.
        // A new trip or an unrelated junction has no inferred incoming direction.
        val previous = lastMatch
        val incoming = when {
            candidateRoad.toNode != null -> null
            previous?.to == node -> previous.from
            previous?.from == node && previous.to == null -> previous.incomingFrom
            else -> null
        }
        val origin = Origin(node, candidateRoad.toNode, incoming)
        approachSpeedMps = speed?.takeIf { it.isFinite() && it >= 1.5 }
        val step = mutable.value.route?.maneuvers?.getOrNull(progress)
        val followsStep = step != null && step.fromNode == node && step.toNode == origin.to
        if (origin.to != null) {
            // A position projection alone cannot establish the direction of travel.
            val delta = candidateRoad.headingDiffRad
            if (!followsStep && (speed == null || speed < 1.5 || course == null ||
                delta == null || kotlin.math.abs(delta) > Math.PI / 4 ||
                candidateRoad.isOneWayCompatible != true))
                return pause(Pause.AMBIGUOUS)
            val a = plan.diagram.nodes.getValue(node)
            val b = plan.diagram.nodes.getValue(origin.to)
            val direction = kotlin.math.atan2(b.east - a.east, b.north - a.north)
            if (course != null && speed != null && speed >= 1.5 &&
                cos(course - direction) < cos(Math.PI / 4)) return pause(Pause.AMBIGUOUS)
        }
        if (origin != road || (origin.to != null && !followsStep && candidateRoad.fraction < projection)) {
            if (pending != null) pause(Pause.POSITION)
            consecutive = 0
            road = origin
        }
        lastMatch = origin
        projection = candidateRoad.fraction
        consecutive++
        // Count independent matched fixes during recovery, withhold all actions until GOOD.
        if (!pose.authorizesExactManeuver) {
            // Keep matching evidence, but never show the recovering fix as a live position.
            mutable.value = mutable.value.copy(stage = Stage.PAUSED, reason = Pause.RECOVERY)
            return
        }
        val xy = pose.positionEnu ?: return pause(Pause.POSITION)
        mutable.value.lastFix?.let { previous ->
            val dt = time - previous.atNs
            if (dt in 1 until quality.outageTimeoutNs) {
                tracked += kotlin.math.hypot(xy[0]-previous.point.east, xy[1]-previous.point.north)
                knownNs += dt
            }
        }
        val current = mutable.value.copy(lastFix = ReliableFix(GroundPoint(xy[0], xy[1]), time))
        val route = current.route
        if (pending != null || route == null) {
            mutable.value = current
            if (pending != null) return
            if (current.reason == Pause.NO_ROUTE && origin == failedOrigin) return
            if (consecutive >= quality.recoveryRequiredFixes) dispatch(node, time, Purpose.LIVE_START)
            return
        }
        val index = if (origin.to != null && !followsStep) -1 else (progress..route.geometryNodes.lastIndex).firstOrNull { route.geometryNodes[it] == node } ?: -1
        // The original suffix was checked for a different incoming edge. Recompute
        // before showing its first instruction, even when the junction is on route.
        val plannedIncoming = if (index == 0) routeApproach else route.geometryNodes.getOrNull(index - 1)
        val changedApproach = incoming != null && incoming != plannedIncoming &&
            index != route.geometryNodes.lastIndex
        if (index < progress || changedApproach) {
            // No old cue may survive even the first suspected departure.
            cancelTranslation()
            mutable.value = current.copy(stage = Stage.PAUSED, reason = Pause.OFF_ROUTE,
                instruction = null, translation = null, nextDistanceM = null)
            if (policy.permitsReroute(true, consecutive)) dispatch(node, time, Purpose.REROUTE)
            return
        }
        // A single erroneous fix at the last junction must not terminate the
        // trip. Preserve the route, but remove the previous spoken/displayed cue.
        if (index == route.geometryNodes.lastIndex && consecutive < quality.recoveryRequiredFixes) {
            cancelTranslation()
            mutable.value = current.copy(stage = Stage.PAUSED, reason = Pause.ARRIVAL_CHECK,
                instruction = null, translation = null, nextDistanceM = null)
            return
        }
        // Use actual diagram coordinates for the uncertainty check. Pilot edge costs
        // are synthetic and must never be compared to a GNSS error in metres.
        val fraction = candidateRoad.fraction
        val backtrack = index == progress && fraction < along && route.maneuvers.getOrNull(index)?.let { step ->
            val a = plan.diagram.nodes.getValue(step.fromNode)
            val b = plan.diagram.nodes.getValue(step.toNode)
            (along - fraction) * kotlin.math.hypot(b.east - a.east, b.north - a.north) > radius
        } == true
        if ((index > progress + 1 || backtrack) && current.stage != Stage.PAUSED) {
            cancelTranslation()
            consecutive = 1
            mutable.value = current.copy(stage = Stage.PAUSED, reason = Pause.AMBIGUOUS,
                instruction = null, translation = null, nextDistanceM = null)
            return
        }
        if (current.stage == Stage.PAUSED && consecutive < quality.recoveryRequiredFixes) {
            mutable.value = if (current.reason == Pause.ARRIVAL_CHECK) current.copy(reason = Pause.POSITION) else current
            return
        }
        guide(route, index, current, fraction)
    }

    private fun guide(route: RouteResult, index: Int, current: Journey = mutable.value, fraction: Double = 0.0) {
        along = fraction
        progress = index
        val roadCue = activeCues.getOrNull(index)
        val step = route.maneuvers.getOrNull(index)
        val remaining = step?.let {
            ((roadCue?.remainingM ?: it.distanceM) - it.distanceM * along).coerceAtLeast(0.0)
        }
        // Provisional lead of four seconds, bounded to 15–80 m. Only preview a signed
        // exit while progressing along the approach, never while at a previous junction.
        val lead = approachSpeedMps?.let { (it * 4.0).coerceIn(15.0, 80.0) }
        val exit = roadCue?.nextIndex?.takeIf { next ->
            val alreadyApproaching = current.stage == Stage.GUIDING &&
                current.route?.requestId == route.requestId && current.announcementIndex == next
            fraction > 0 && remaining != null && remaining > 0.0 &&
                (alreadyApproaching || lead != null && remaining <= lead) &&
                next < route.maneuvers.size && route.maneuvers[next].fromNode in plan.mapRegion?.junctions.orEmpty()
        }
        val announcementIndex = exit ?: roadCue?.startIndex ?: index
        val instruction = when {
            exit != null -> "At the next junction, " + route.maneuvers[exit].instruction.replaceFirstChar { it.lowercase() }
            announcementIndex == 0 && skippedDistance > 0.0 -> "Continue on the current road"
            fraction > 0 && step?.instruction?.startsWith("Turn ", ignoreCase = true) == true ->
                "Continue on the current road"
            else -> step?.instruction
        }
        if (matchedWithImu && !fused()) return pause(Pause.POSITION)
        val satellite = estimator.uiPoseFlow.value.mode == EstimatorMode.SATELLITE_ONLY
        val reliable = current.lastReliableNs?.let(::fresh) == true && estimator.uiPoseFlow.value.authorizesExactManeuver
        val decision = policy.evaluate(GuidancePolicyInput(
            fixReliable = reliable,
            sensorTimingValid = motion.timingValid(now()), mountValid = motion.mounted, satelliteOnly = satellite,
            candidateManeuvers = listOfNotNull(instruction), networkAvailable = false
        ))
        val arrived = index == route.geometryNodes.lastIndex && reliable &&
            consecutive >= quality.recoveryRequiredFixes
        val next = decision.instructionToShow?.takeIf { !arrived && decision.mode == GuidanceMode.ACTIVE }
            ?.let { Cue(route.requestId, announcementIndex, it) }
        if (next != cue) cancelTranslation()
        mutable.value = current.copy(
            translation = current.translation.takeIf { next != null && next == cue },
            stepIndex = index,
            announcementIndex = announcementIndex,
            nextDistanceM = remaining,
            stage = when {
                arrived -> Stage.ARRIVED
                decision.mode == GuidanceMode.ACTIVE -> Stage.GUIDING
                else -> Stage.PAUSED
            },
            route = route, instruction = next?.text, pending = null, reason = null
        )
        refreshTranslation()
    }

    private fun cancelTranslation() {
        cue = null
        translating?.cancel()
        translating = null
    }

    // English is already visible. Only replace the current policy-approved cue.
    private fun refreshTranslation() {
        val config = plan.translation ?: return
        val live = mutable.value
        if (live.stage != Stage.GUIDING) return
        val next = Cue(live.route?.requestId ?: return, live.announcementIndex, live.instruction ?: return)
        if (!config.isOnline()) {
            cancelTranslation()
            if (live.translation != null) mutable.value = live.copy(translation = null)
            return
        }
        if (cue == next) return
        cue = next
        translating = scope.launch {
            val result = runInterruptible(Dispatchers.IO) {
                config.coordinator.translateInstruction(next.text, config.language, isOnline = true)
            }
            val current = mutable.value
            if (result.usedFallback || stopped || cue != next || current.stage != Stage.GUIDING ||
                current.route?.requestId != next.request || current.instruction != next.text ||
                !authorized() || !fresh(lastObservation) || !plan.healthy() || !config.isOnline()) return@launch
            mutable.value = current.copy(translation = result)
        }
    }

    private fun dispatch(node: String, time: Long, purpose: Purpose) {
        val ticket = Ticket(plan.pack, RouteRequest(id, ++sequence, plan.pack.version, node, plan.destination,
            firstHop = road?.to, incomingFrom = road?.incomingFrom), time, purpose)
        failedOrigin = null
        pending = ticket
        mutable.value = mutable.value.copy(stage = if (purpose == Purpose.REROUTE) Stage.REROUTING else Stage.ROUTING,
            pending = sequence, reason = null, instruction = null, nextDistanceM = null)
        work = scope.launch {
            val result = try {
                withContext(worker) { plan.calculate(ticket) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            complete(ticket, result)
        }
    }

    internal fun complete(ticket: Ticket, reply: Reply?) {
        val request = ticket.request
        if (stopped || ticket != pending || mutable.value.pending != request.requestId) return
        // Snapshot worker-owned collections before checking or publishing any cue.
        val route = reply?.route?.let {
            it.copy(geometryNodes = it.geometryNodes.toList(), maneuvers = it.maneuvers.toList())
        }
        if (reply != null && (reply.pack != plan.pack || route?.tripId != id ||
                route.requestId != request.requestId || route.regionVersion != plan.pack.version)) return
        pending = null
        work = null
        if (!authorized() || !fresh(lastObservation) || !fresh(ticket.poseNs) || road != Origin(request.startNode, request.firstHop, request.incomingFrom))
            return pause(Pause.POSITION)
        if (!plan.healthy()) return pause(Pause.REGION)
        if (route == null || !plan.accepts(request, route)) {
            failedOrigin = road
            return pause(Pause.NO_ROUTE)
        }
        routeApproach = request.incomingFrom
        activeCues = plan.mapRegion?.let { roadCues(route.maneuvers, it.junctions) }.orEmpty()
        skippedDistance = (route.maneuvers.firstOrNull()?.distanceM ?: 0.0) * projection
        guide(route, 0, fraction = projection)
    }

    fun tick() {
        if (stopped || mutable.value.stage == Stage.ARRIVED) return
        estimator.tick(now())
        if (matchedWithImu && !fused()) return pause(Pause.POSITION)
        if (!plan.healthy()) return pause(Pause.REGION)
        if (!authorized() || lastObservation >= 0 && !fresh(lastObservation) ||
            pending?.let { !fresh(it.poseNs) } == true) return pause(Pause.POSITION)
        refreshTranslation()
    }

    private fun cancelPending() {
        pending = null
        work?.cancel()
        work = null
    }

    private fun pause(reason: Pause) {
        cancelTranslation()
        cancelPending()
        consecutive = 0
        road = null
        mutable.value = mutable.value.copy(
            stage = Stage.PAUSED, pending = null, instruction = null, translation = null, nextDistanceM = null,
            route = if (reason == Pause.NO_ROUTE || reason == Pause.REGION) null else mutable.value.route,
            reason = reason)
    }

    fun stop(interrupted: Boolean = false, detach: () -> Unit) {
        if (stopped) return
        // Detach reads the receipt after STOPPED clears the route and last location.
        val receipt = totals(now())
        finalTotals = receipt.copy(interrupted = interrupted && !receipt.arrived)
        stopped = true
        mutable.value = Journey(id, plan.pack, Stage.STOPPED, diagram = plan.diagram)
        cancelPending()
        cancelTranslation()
        workers.cancel()
        motion.stop()
        try { detach() } finally {
            CoroutineScope(Dispatchers.IO).launch {
                workers.join()
                plan.release()
            }
        }
    }
}

/** Small-area tangent plane for the synthetic pilot. */
internal fun localPosition(origin: EnuOrigin, lat: Double, lon: Double) = doubleArrayOf(
    Math.toRadians(lon - origin.lonDeg) * 6378137.0 * cos(Math.toRadians(origin.latDeg)),
    Math.toRadians(lat - origin.latDeg) * 6378137.0
)
