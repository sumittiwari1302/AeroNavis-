package org.aeronavis.app.trip.coordinator

import androidx.room.Room
import com.aeronavis.core.maps.router.GraphEdge
import com.aeronavis.core.maps.router.LocalCarRouter
import com.aeronavis.core.navigation.quality.FixQualityState
import com.aeronavis.core.sensors.capture.CapturedImuSample
import com.aeronavis.core.sensors.capture.ImuSource
import com.aeronavis.core.sensors.health.ThermalLevel
import com.aeronavis.core.voice.InstructionTranslator
import com.aeronavis.core.voice.VoiceLanguage
import com.aeronavis.core.voice.VoiceNavigationCoordinator
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.aeronavis.app.*
import org.aeronavis.app.trip.estimator.ParkedCheck
import org.aeronavis.driving.Condition
import org.aeronavis.driving.Marker
import org.aeronavis.maps.search.LocalSearch
import org.aeronavis.preview.*
import org.aeronavis.regions.LocalMap
import org.aeronavis.regions.PilotCatalog
import org.aeronavis.regions.RegionManager
import org.aeronavis.storage.regions.*
import org.aeronavis.storage.transfer.*
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import kotlin.coroutines.ContinuationInterceptor

class TripCoordinatorTest {
    @get:Rule val temp = TemporaryFolder()
    private var clock = 10_000_000_000L
    private val released = CompletableDeferred<Unit>()
    private lateinit var restart: suspend () -> LivePlan
    private val restartedRelease = CompletableDeferred<Unit>()
    private lateinit var fixes: Map<String, org.aeronavis.maps.search.Point>
    private lateinit var graph: PilotGraph
    private lateinit var control: CoroutineDispatcher

    private fun journey(test: suspend (LivePlan) -> Unit) = runBlocking {
        control = coroutineContext[ContinuationInterceptor] as CoroutineDispatcher
        val root = temp.root.toPath().toRealPath()
        val staging = root.resolve("transfer")
        suspend fun openCatalog() = RegionRepository.open(root.resolve("catalog"), staging, PilotCatalog.verifier,
            builder = { Room.databaseBuilder<RegionDatabase>(it.toString()) }, checks = LocalMap.Companion::verify)
        var repo = openCatalog()
        val manager = RegionManager(repo, RegionTransfer(staging, PilotCatalog.verifier), staging, PilotCatalog.offers)
        try {
            manager.refresh()
            manager.start(ArchiveSource.local { requireNotNull(javaClass.getResourceAsStream("/pilot-1.zip")) })
            manager.close()
            repo.close()
            repo = openCatalog()
            val region = PilotCatalog.offers.first().region
            val pin = requireNotNull(repo.pin(region))
            graph = PilotGraph(pin.snapshot)
            val search = LocalSearch.open(pin, { true }) { _, node -> graph.points[node] }
            val preview = PreviewController(this, pin.snapshot, search, graph.planner, "Synthetic pilot",
                nodePoints = graph.points)
            try {
                assertTrue(preview.selectManualStart(graph.points.getValue("B"), "Station", "B"))
                preview.submitQuery("Pragati Maidan")
                val hits = withTimeout(5000) {
                    preview.state.first { !it.searchLoading && it.searchResults.isNotEmpty() }
                }
                assertTrue(preview.selectDestinationPlace(hits.searchResults.single()))
                val request = requireNotNull(preview.requestRoutePreview())
                val ready = withTimeout(5000) { preview.state.first { it.routePhase == PreviewPhase.READY } }
                assertEquals("B", ready.route!!.geometryNodes.first())
                val lease = requireNotNull(repo.pin(region))
                // Keep one-second movements physically plausible despite kilometre-scale artwork.
                val anchor = graph.points.getValue("C")
                fixes = graph.points.keys.associateWith { node ->
                    org.aeronavis.maps.search.Point(
                        anchor.longitude + if (node in listOf("A","B")) 0.0003 else 0.0,
                        anchor.latitude + if (node in listOf("D","B")) 0.0003 else 0.0)
                }
                val live = PilotGraph(lease.snapshot, fixes)
                assertNull(live.plan(ready, request + 1) {})
                assertNull(live.plan(ready.copy(manifestDigest = "other"), request) {})
                val plan = requireNotNull(live.plan(ready, request) {
                    lease.close()
                    released.complete(Unit)
                })
                preview.dropDestinationPin(graph.points.getValue("C"), "Market", "C")
                assertNull(live.plan(preview.state.value, request) {})
                restart = {
                    preview.dropDestinationPin(graph.points.getValue("A"), "Sample", "A")
                    val next = requireNotNull(preview.requestRoutePreview())
                    val valid = preview.state.first { it.routePhase == PreviewPhase.READY }
                    val newPin = requireNotNull(repo.pin(region))
                    requireNotNull(PilotGraph(newPin.snapshot, fixes).plan(valid, next) {
                        newPin.close()
                        restartedRelease.complete(Unit)
                    })
                }
                withTimeout(10000) {
                    test(plan)
                    released.await()
                }
            } finally {
                preview.close()
                pin.close()
            }
        } finally {
            repo.close()
        }
    }

    @Test fun parkedStartCancelsCalibrationOnMotionButKeepsRouting() = journey { plan ->
        val trips = TripController()
        val id = requireNotNull(trips.startGuidance(plan.copy(parkedAtNs = clock), true, control, { clock }) {
            Access.READY
        })
        assertTrue(trips.attach(id) {})
        val motion = requireNotNull(trips.motion(id))
        assertEquals(ParkedCheck.COLLECTING, motion.parkedCheck)
        val pt = fixes.getValue("C")
        repeat(3) {
            clock += 1_000_000_000L
            trips.location(id, Access.READY, clock, pt.latitude, pt.longitude, 4.0, speed = 2.0)
        }
        assertEquals(ParkedCheck.REJECTED, motion.parkedCheck)
        val active = requireNotNull(trips.state.value.journey).first { it.stage == Stage.GUIDING }
        assertEquals(listOf("C", "A"), active.route!!.geometryNodes)
        trips.stop(id)
    }

    @Test fun previewWrongTurnRecoveryStopAndRestart() = journey { plan ->
        val trips = TripController()
        val requests = mutableListOf<Ticket>()
        val gate = CompletableDeferred<Unit>()
        val routing = CompletableDeferred<Unit>()
        val held = plan.copy(calculate = {
            requests.add(it)
            if (requests.size == 2) {
                routing.complete(Unit)
                gate.await()
            }
            plan.calculate(it)
        })
        fun start(access: Access) = trips.startGuidance(held, true, control, { clock }) { access }
        assertNull(start(Access.APPROXIMATE))
        val id = requireNotNull(start(Access.READY))
        var detached = false
        assertTrue(trips.attach(id) { detached = true })
        assertFalse(trips.attach(id) { fail() })
        val state = requireNotNull(trips.state.value.journey)
        fun fix(node: String, step: Long = 1_000_000_000L) {
            val pt = fixes.getValue(node)
            clock += step
            trips.location(id, Access.READY, clock, pt.latitude, pt.longitude, 4.0)
        }
        assertEquals(Stage.ACQUIRING, state.value.stage)
        repeat(3) { fix("C") }
        assertEquals(Stage.ROUTING, state.value.stage)
        val active = state.first { it.stage == Stage.GUIDING }
        assertEquals(listOf("C", "A"), active.route!!.geometryNodes)
        assertNotNull(active.instruction)
        val driving = active.drivingView(clock)
        assertEquals(Condition.GOOD, driving.condition)
        assertEquals(Marker.LIVE, driving.marker)
        assertNotNull(driving.distance)
        assertTrue(driving.map.credits.contains("ODbL"))
        trips.location(id, Access.READY, clock + 1, 0.0, 0.0, 30.0)
        // Reject an observation from the future even when its accuracy is poor.
        assertEquals(Condition.LOST, state.value.drivingView(clock).condition)
        clock += 1_000_000_000L
        trips.location(id, Access.READY, clock, 0.0, 0.0, 30.0)
        val weak = state.value.drivingView(clock)
        assertEquals(Condition.WEAK, weak.condition)
        assertEquals(driving.point, weak.point)
        assertNull(weak.distance)
        repeat(3) { fix("C") }
        assertEquals(Condition.GOOD, state.value.drivingView(clock).condition)
        fix("D")
        assertNull(state.value.instruction)
        fix("D", 0)
        fix("D")
        assertEquals(Stage.PAUSED, state.value.stage)
        fix("D")
        assertEquals(Stage.REROUTING, state.value.stage)
        routing.await()
        val recreated = requireNotNull(trips.state.value.journey)
        assertSame(state, recreated)
        assertEquals(Stage.REROUTING, recreated.first().stage)
        fix("D")
        gate.complete(Unit)
        val rerouted = recreated.first { it.stage == Stage.GUIDING }
        assertEquals(listOf("D", "C", "A"), rerouted.route!!.geometryNodes)
        assertEquals(listOf(plan.previewId + 1, plan.previewId + 2), requests.map { it.request.requestId })
        assertEquals(listOf(Purpose.LIVE_START, Purpose.REROUTE), requests.map { it.purpose })
        clock += 3_000_000_000L
        trips.tick(id)
        assertEquals(Pause.POSITION, state.value.reason)
        val paused = state.value.drivingView(clock)
        assertEquals(Marker.LAST, paused.marker)
        assertNull(paused.distance)
        assertEquals("Last fix 3s ago", paused.detail)
        repeat(2) { fix("C") }
        assertNull(state.value.instruction)
        fix("C")
        assertEquals(Stage.GUIDING, state.value.stage)
        fix("A")
        assertEquals(Condition.CONFIRMING_ARRIVAL, state.value.drivingView(clock).condition)
        repeat(2) { fix("A") }
        assertEquals(Stage.ARRIVED, state.value.stage)
        trips.stop(id)
        assertTrue(detached)
        assertEquals(Stage.STOPPED, state.value.stage)
        assertNull(state.value.route)
        released.await()
        val fresh = TripController()
        assertNull(fresh.state.value.journey)
        assertFalse(fresh.attach(id) { fail() })
        val next = requireNotNull(fresh.startGuidance(restart(), true, control, { clock }) { Access.READY })
        assertNotEquals(id, next)
        assertTrue(fresh.attach(next) {})
        fresh.location(id, Access.READY, clock, 0.0, 0.0, 1.0)
        assertEquals(Stage.ACQUIRING, fresh.state.value.journey!!.value.stage)
        val pt = fixes.getValue("C")
        repeat(3) {
            clock += 1_000_000_000L
            fresh.location(next, Access.READY, clock, pt.latitude, pt.longitude, 4.0)
        }
        fresh.state.value.journey!!.first { it.stage == Stage.GUIDING }
        fresh.checkAccess(next, Access.DENIED)
        restartedRelease.await()
        assertNull(fresh.state.value.id)
    }
    private fun TripCoordinator.observe(node: String, count: Int = 3) {
        val point = fixes.getValue(node)
        repeat(count) {
            clock += 1_000_000_000L
            location(clock, point.latitude, point.longitude, 4.0)
        }
    }

    @Test fun staleRepliesAndNonCooperativeWorkerCannotReviveTrip() = journey { plan ->
        val started = CompletableDeferred<Ticket>()
        val finish = CompletableDeferred<Unit>()
        val exited = CompletableDeferred<Unit>()
        val held = plan.copy(calculate = { ticket ->
            withContext(NonCancellable) {
                started.complete(ticket)
                finish.await()
                plan.calculate(ticket).also { exited.complete(Unit) }
            }
        })
        val owner = TripCoordinator("trip", held, control, { clock }, { true })
        owner.observe("C")
        val ticket = started.await()
        val good = plan.calculate(ticket)
        val waiting = owner.state.value
        owner.complete(ticket, good.copy(pack = plan.pack.copy(digest = "other")))
        owner.complete(ticket, good.copy(route = good.route.copy(regionVersion = "other")))
        owner.complete(ticket, good.copy(route = good.route.copy(requestId = 0)))
        owner.complete(ticket, good.copy(route = good.route.copy(tripId = "old")))
        assertEquals(waiting, owner.state.value)
        var detached = false
        owner.stop { detached = true }
        assertTrue(detached)
        owner.complete(ticket, good)
        assertFalse(released.isCompleted)
        finish.complete(Unit)
        released.await()
        assertTrue(exited.isCompleted)
        assertEquals(Stage.STOPPED, owner.state.value.stage)
        assertNull(owner.state.value.route)
    }

    @Test fun supersededRerouteCancelsBeforeNewGuidance() = journey { plan ->
        val started = CompletableDeferred<Ticket>()
        val cancelled = CompletableDeferred<Unit>()
        val held = plan.copy(calculate = { ticket ->
            if (ticket.request.startNode == "D") {
                started.complete(ticket)
                try { awaitCancellation() } finally { cancelled.complete(Unit) }
            }
            plan.calculate(ticket)
        })
        val owner = TripCoordinator("trip", held, control, { clock }, { true })
        owner.observe("C")
        val original = owner.state.first { it.stage == Stage.GUIDING }
        owner.observe("D")
        val stale = started.await()
        owner.observe("C", 1)
        cancelled.await()
        assertNull(owner.state.value.pending)
        owner.complete(stale, plan.calculate(stale))
        assertNull(owner.state.value.instruction)
        owner.observe("C", 2)
        assertEquals(original.route, owner.state.value.route)
        assertEquals(Stage.GUIDING, owner.state.value.stage)
        owner.stop {}
    }

    @Test fun malformedFixBlocksOlderCallbacksButFutureTimeDoesNotPoisonRecovery() = journey { plan ->
        val owner = TripCoordinator("invalid", plan, control, { clock }, { true })
        try {
            owner.observe("C")
            withTimeout(3000) { owner.state.first { it.stage == Stage.GUIDING } }
            val point = fixes.getValue("C")
            clock += 1_000_000_000L
            owner.location(clock, Double.NaN, point.longitude, 1.0)
            for (delay in 3L downTo 0L) owner.location(clock - delay, point.latitude, point.longitude, 1.0)
            assertEquals(Stage.PAUSED, owner.state.value.stage)
            assertNull(owner.state.value.instruction)
            owner.location(Long.MAX_VALUE, point.latitude, point.longitude, 1.0)
            owner.observe("C")
            assertEquals(Stage.GUIDING, owner.state.value.stage)
        } finally {
            owner.stop {}
            released.await()
        }
    }

    @Test fun spokenCueSurvivesReattachmentAndExpiresWithoutServiceTick() = journey { plan ->
        val owner = TripCoordinator("voice", plan.copy(speakLocally = true), control, { clock }, { true })
        try {
            owner.observe("C")
            val live = withTimeout(3000) { owner.state.first { it.stage == Stage.GUIDING } }
            val key = requireNotNull(live.route).requestId to live.announcementIndex
            assertTrue(owner.speakLocally)
            assertTrue(owner.canAnnounce(key))
            assertFalse(owner.canAnnounce(key.first to key.second + 1))
            assertFalse(owner.canAnnounce(key.first + 1 to key.second))
            owner.playbackStarted(key)
            assertTrue(owner.currentAnnouncement(key))
            assertFalse(owner.canAnnounce(key))
            clock += 3_000_000_000L
            assertFalse(owner.currentAnnouncement(key))
            owner.tick()
            owner.observe("C")
            assertEquals(Stage.GUIDING, owner.state.value.stage)
            assertFalse(owner.canAnnounce(key))
        } finally {
            owner.stop {}
            released.await()
        }
    }

    @Test fun delayedFixAfterDeadlineWithdrawsCueBeforeWatchdogRuns() = journey { plan ->
        val owner = TripCoordinator("delayed", plan, control, { clock }, { true })
        try {
            owner.observe("C")
            withTimeout(3000) { owner.state.first { it.stage == Stage.GUIDING } }
            val point = fixes.getValue("C")
            repeat(3) {
                // Delivery misses the previous fix's deadline, even though sample times are only 2 s apart.
                clock += 3_000_000_000L
                val delayed = clock - 1_000_000_000L
                owner.location(delayed, point.latitude, point.longitude, 4.0)
                assertEquals(FixQualityState.RECOVERY, owner.qualityState())
                val view = owner.state.value.drivingView(clock)
                assertEquals(Condition.RECOVERING, view.condition)
                assertEquals(Marker.LAST, view.marker)
                assertNull(view.distance)
                assertEquals(Stage.PAUSED, owner.state.value.stage)
                assertNull(owner.state.value.instruction)
                assertNull(owner.state.value.translation)
                assertNull(owner.state.value.nextDistanceM)
                owner.location(delayed, point.latitude, point.longitude, 4.0)
                owner.observe("C", 1)
                assertEquals(Stage.PAUSED, owner.state.value.stage)
                owner.observe("C", 1)
                assertEquals(Stage.GUIDING, owner.state.value.stage)
                assertEquals(FixQualityState.GOOD, owner.qualityState())
            }
        } finally {
            owner.stop {}
            released.await()
        }
    }

    @Test fun weakFixSuppressesGoodStatusAndCannotBeReplacedByOlderFixes() = journey { plan ->
        val owner = TripCoordinator("weak", plan, control, { clock }, { true })
        try {
            owner.observe("C")
            owner.state.first { it.stage == Stage.GUIDING }
            val point = fixes.getValue("C")
            clock += 1_000_000_000L
            owner.location(clock, point.latitude, point.longitude, 40.0)
            assertEquals(Condition.WEAK, owner.state.value.drivingView(clock).condition)
            assertEquals(FixQualityState.DEGRADED, owner.qualityState())
            for (delay in listOf(3L, 2L, 1L, 0L)) {
                owner.location(clock - delay, point.latitude, point.longitude, 4.0)
            }
            assertEquals(Pause.WEAK, owner.state.value.reason)
            assertNull(owner.state.value.instruction)
            clock += 2_000_000_000L
            owner.tick()
            assertEquals(FixQualityState.OUTAGE, owner.qualityState())
            owner.observe("C")
            assertEquals(Stage.GUIDING, owner.state.value.stage)
        } finally {
            owner.stop {}
            released.await()
        }
    }

    @Test fun unreliablePoseLostPackAndFailedRerouteWithholdInstructions() = journey { plan ->
        var available = true
        val guarded = plan.copy(healthy = { available }, calculate = { ticket ->
            if (ticket.request.startNode == "D") error("no route")
            plan.calculate(ticket)
        })
        val owner = TripCoordinator("trip", guarded, control, { clock }, { true })
        val pt = fixes.getValue("C")
        owner.location(clock - 1, pt.latitude, pt.longitude, 4.0)
        assertEquals(Pause.POSITION, owner.state.value.reason)
        owner.location(clock, pt.latitude, pt.longitude, 90.0)
        assertEquals(Pause.POSITION, owner.state.value.reason)
        owner.location(clock, 0.0, 0.0, 4.0)
        assertEquals(Pause.POSITION, owner.state.value.reason) // repeated timestamp
        clock++
        owner.location(clock, 0.0, 0.0, 4.0)
        assertEquals(Pause.AMBIGUOUS, owner.state.value.reason)
        owner.observe("C")
        owner.state.first { it.stage == Stage.GUIDING }
        owner.observe("D")
        val failed = owner.state.first { it.reason == Pause.NO_ROUTE }
        assertNull(failed.instruction)
        assertNull(failed.route)
        owner.observe("D")
        assertEquals(Pause.NO_ROUTE, owner.state.value.reason)
        available = false
        owner.tick()
        assertEquals(Pause.REGION, owner.state.value.reason)
        owner.stop {}
    }
    @Test fun expiredOriginCannotBeRescuedByNewerFix() = journey { plan ->
        val started = CompletableDeferred<Ticket>()
        val owner = TripCoordinator("trip", plan.copy(calculate = { ticket ->
            started.complete(ticket)
            awaitCancellation()
        }), control, { clock }, { true })
        owner.observe("C")
        val old = started.await()
        owner.observe("C")
        owner.complete(old, plan.calculate(old))
        assertEquals(Pause.POSITION, owner.state.value.reason)
        assertNull(owner.state.value.route)
        owner.stop {}
    }
    @Test fun translatedCueTracksConnectivityAndRouteWithoutChangingRouting() = journey { plan ->
        var online = true
        var networkError = false
        val calls = AtomicInteger()
        val translator = InstructionTranslator { text, language ->
            calls.incrementAndGet()
            if (language == VoiceLanguage.HI_IN) "अनुवाद $text" else null
        }
        val config = TripTranslation(VoiceNavigationCoordinator(null, translator = translator),
            VoiceLanguage.HI_IN) {
            if (networkError) throw SecurityException()
            online
        }
        val owner = TripCoordinator("trip", plan.copy(translation = config), control, { clock }, { true })
        try {
            owner.observe("C")
            val translated = owner.state.first { it.translation != null }
            assertEquals("अनुवाद ${translated.instruction}", translated.drivingView(clock).title)
            owner.observe("C", 1)
            assertEquals(translated.translation, owner.state.value.translation)
            online = false
            owner.tick()
            val offline = owner.state.value
            assertNull(offline.translation)
            assertEquals(translated.instruction, offline.drivingView(clock).title)
            assertEquals(translated.route, offline.route)
            online = true
            owner.tick()
            owner.state.first { it.translation != null }
            assertEquals(1, calls.get())
            owner.observe("D", 1)
            assertNull(owner.state.value.translation)
            assertEquals(Condition.OFF_ROUTE, owner.state.value.drivingView(clock).condition)
            owner.observe("D", 2)
            val rerouted = owner.state.first { it.translation != null }
            assertNotEquals(translated.route, rerouted.route)
            assertEquals("अनुवाद ${rerouted.instruction}", rerouted.drivingView(clock).title)
            assertEquals(2, calls.get())
            networkError = true
            owner.tick()
            assertEquals(rerouted.instruction, owner.state.value.drivingView(clock).title)
        } finally {
            owner.stop {}
        }
    }

    @Test fun lateTranslationCannotReviveAPausedInstruction() = journey { plan ->
        val started = CompletableDeferred<Unit>()
        val finish = CountDownLatch(1)
        val returned = CompletableDeferred<Unit>()
        val translator = InstructionTranslator { _, _ ->
            started.complete(Unit)
            try {
                finish.await(3, TimeUnit.SECONDS)
            } catch (_: InterruptedException) {
                // Simulate a client that returns a value despite cancellation.
            }
            returned.complete(Unit)
            "पुराना निर्देश"
        }
        val config = TripTranslation(VoiceNavigationCoordinator(null, translator = translator),
            VoiceLanguage.HI_IN) { true }
        val owner = TripCoordinator("trip", plan.copy(translation = config), control, { clock }, { true })
        try {
            owner.observe("C")
            started.await()
            val active = owner.state.value
            assertEquals(active.instruction, active.drivingView(clock).title)
            clock += 3_000_000_000L
            owner.tick()
            finish.countDown()
            returned.await()
            yield()
            assertEquals(Stage.PAUSED, owner.state.value.stage)
            assertNull(owner.state.value.translation)
            assertNull(owner.state.value.instruction)
        } finally {
            finish.countDown()
            owner.stop {}
        }
    }

    @Test fun reflectedSequenceCannotAdvanceOrReroute() = journey { plan ->
        val owner = TripCoordinator("replay",plan,control,{ clock },{ true })
        try {
            owner.observe("C")
            val guiding = owner.state.first { it.stage == Stage.GUIDING }
            val pt = fixes.getValue("C")
            repeat(3) {
                clock += 1_000_000_000L
                owner.location(clock,pt.latitude + 0.004,pt.longitude,3.0)
                val state = owner.state.value
                assertEquals(Stage.PAUSED,state.stage)
                assertEquals(guiding.route,state.route)
                assertEquals(guiding.lastFix,state.lastFix)
                assertNull(state.instruction)
                assertNull(state.pending)
            }
        } finally {
            owner.stop {}
            released.await()
        }
    }

    @Test fun rejoiningViaDifferentApproachCannotResumeProhibitedTurn() = journey { plan ->
        val router = LocalCarRouter(fixes.keys, listOf(
            GraphEdge("D", "C", 33.0), GraphEdge("C", "A", 29.0),
            GraphEdge("C", "B", 44.0), GraphEdge("B", "A", 33.0)
        ), setOf("D->C" to "C->A"))
        val live = plan.copy(accepts = router::accepts, calculate = {
            Reply(plan.pack, router.submitRequest(it.request))
        })
        val owner = TripCoordinator("approach", live, control, { clock }, { true })
        try {
            owner.observe("C")
            val initial = withTimeout(5000) { owner.state.first { it.stage == Stage.GUIDING } }
            assertEquals(listOf("C", "A"), initial.route!!.geometryNodes)
            // Two southbound projections on D -> C, then three fixes at C.
            // The original C -> A turn is now illegal even though C is on the route.
            val c = fixes.getValue("C")
            val d = fixes.getValue("D")
            for (fraction in listOf(0.5, 0.75)) {
                clock += 1_000_000_000L
                owner.location(clock, d.latitude + fraction * (c.latitude - d.latitude),
                    c.longitude, 1.0, speed = 8.0, course = Math.PI)
                assertNull(owner.state.value.instruction)
            }
            owner.observe("C")
            assertEquals(Stage.REROUTING, owner.state.value.stage)
            assertNull(owner.state.value.instruction)
            val replacement = withTimeout(5000) { owner.state.first { it.stage == Stage.GUIDING } }
            assertEquals(listOf("C", "B", "A"), replacement.route!!.geometryNodes)
            owner.observe("C", 1)
            assertEquals(Stage.GUIDING, owner.state.value.stage)
        } finally {
            owner.stop {}
            released.await()
        }
    }

    @Test fun halfwayUsesCurrentDirectedLeg() = journey { plan ->
        val owner = TripCoordinator("project",plan,control,{ clock },{ true })
        try {
            owner.observe("C")
            val live = owner.state.first { it.stage == Stage.GUIDING }
            val start = fixes.getValue("C")
            val end = fixes.getValue("A")
            clock += 1_000_000_000L
            owner.location(clock,start.latitude,(start.longitude+end.longitude)/2,2.0, speed=15.0, course=Math.PI/2)
            assertEquals(live.nextDistanceM!!/2, owner.state.value.nextDistanceM!!,1e-4)
            assertEquals(live.instruction,owner.state.value.instruction)
        } finally {
            owner.stop {}
            released.await()
        }
    }

    @Test fun mountedTripPausesOnLossAndNeedsIndependentRecoveryFixes() = journey { plan ->
        val owner = TripCoordinator("mounted", plan.copy(parkedAtNs = clock), control, { clock }, { true })
        val start = fixes.getValue("C")
        val end = fixes.getValue("A")
        val length = plan.diagram.nodes.getValue("A").east - plan.diagram.nodes.getValue("C").east
        val motion = owner.motion
        try {
            // Level phone, +X east. Calibrate at rest before accelerating along C to A.
            for (i in 1..1400) {
                clock += 10_000_000L
                val accel = if (i in 601..1000) 1f else 0f
                motion.orientation(clock, doubleArrayOf(1.0, 0.0, 0.0, 0.0))
                motion.accept(CapturedImuSample(ImuSource.GYRO, clock, clock, FloatArray(3), 3))
                motion.accept(CapturedImuSample(ImuSource.ACCEL, clock, clock, floatArrayOf(accel, 0f, 9.80665f), 3))
                if (i % 100 != 0) continue
                motion.checkHealth(clock, ThermalLevel.NONE)
                if (i in 300..500) owner.location(clock, start.latitude, start.longitude, 1.0)
                if (i == 500) withTimeout(5000) { owner.state.first { it.stage == Stage.GUIDING } }
                if (i in 600..1000) {
                    val t = (i - 600) / 100.0
                    val fraction = (3 * t + t * t / 2) / length
                    owner.location(clock, start.latitude, start.longitude + fraction * (end.longitude - start.longitude),
                        1.0, declination = 0.0, speed = 3 + t, course = Math.PI / 2)
                    assertEquals(ParkedCheck.READY, motion.parkedCheck)
                    assertEquals(i >= 900, motion.mounted)
                }
                owner.tick()
                if (i == 1000) {
                    assertTrue(owner.fused())
                    assertEquals(Stage.GUIDING, owner.state.value.stage)
                    assertNotNull(owner.state.value.instruction)
                }
            }
            assertFalse(owner.fused())
            assertEquals(FixQualityState.OUTAGE, owner.qualityState())
            assertEquals(Stage.PAUSED, owner.state.value.stage)
            assertNull(owner.state.value.instruction)
            assertEquals(Marker.LAST, owner.state.value.drivingView(clock).marker)
            assertEquals(1000L, owner.totals(clock).outageMs)
            owner.location(clock, end.latitude, end.longitude, 1.0)
            repeat(3) { owner.location(clock, end.latitude, end.longitude, 1.0) }
            owner.observe("A", 1)
            assertEquals(FixQualityState.RECOVERY, owner.qualityState())
            assertFalse(owner.totals(clock).arrived)
            assertNull(owner.state.value.instruction)
            owner.observe("A", 1)
            assertEquals(FixQualityState.GOOD, owner.qualityState())
            assertEquals(Stage.ARRIVED, owner.state.value.stage)
            assertFalse(owner.fused())
        } finally {
            owner.stop {}
            released.await()
        }
    }

    @Test fun silentSensorsCannotLeaveQualityGood() = journey { plan ->
        val owner = TripCoordinator("silence", plan, control, { clock }, { true })
        try {
            owner.observe("C")
            owner.state.first { it.stage == Stage.GUIDING }
            clock += 3_000_000_000L
            owner.tick()
            assertEquals(FixQualityState.OUTAGE, owner.qualityState())
            owner.observe("C", 2)
            assertEquals(FixQualityState.RECOVERY, owner.qualityState())
            assertNull(owner.state.value.instruction)
            owner.observe("C", 1)
            assertEquals(Stage.GUIDING, owner.state.value.stage)
        } finally {
            owner.stop {}
            released.await()
        }
    }

    @Test fun aSingleJumpAcrossAnUnseenLegCannotDeclareArrival() = journey { plan ->
        val owner = TripCoordinator("skip", plan, control, { clock }, { true })
        try {
            owner.observe("D")
            val route = owner.state.first { it.stage == Stage.GUIDING }.route!!
            assertEquals(listOf("D", "C", "A"), route.geometryNodes)
            owner.observe("A", 1)
            assertEquals(Stage.PAUSED, owner.state.value.stage)
            assertFalse(owner.totals(clock).arrived)
            assertNull(owner.state.value.instruction)
            owner.observe("A", 2)
            assertEquals(Stage.ARRIVED, owner.state.value.stage)
        } finally {
            owner.stop {}
            released.await()
        }
    }

    @Test fun alteredInstructionCannotReachGuidance() = journey { plan ->
        val corrupt = plan.copy(calculate = { ticket ->
            val reply = plan.calculate(ticket)
            val leg = reply.route.maneuvers.single().copy(instruction = "Make a U-turn")
            reply.copy(route = reply.route.copy(maneuvers = listOf(leg)))
        })
        val owner = TripCoordinator("cue", corrupt, control, { clock }, { true })
        try {
            owner.observe("C")
            val result = owner.state.first { it.stage == Stage.GUIDING || it.reason == Pause.NO_ROUTE }
            assertEquals(Pause.NO_ROUTE, result.reason)
            assertNull(result.instruction)
            assertNull(result.translation)
        } finally {
            owner.stop {}
            released.await()
        }
    }

    @Test fun routeMustMatchPinnedEdgeCosts() = journey { plan ->
        val corrupt = plan.copy(calculate = { ticket ->
            val reply = plan.calculate(ticket)
            val leg = reply.route.maneuvers.single().copy(distanceM = 500.0)
            reply.copy(route = reply.route.copy(maneuvers = listOf(leg), totalDistanceM = 500.0))
        })
        val owner = TripCoordinator("cost", corrupt, control, { clock }, { true })
        try {
            owner.observe("C")
            val result = owner.state.first { it.stage == Stage.GUIDING || it.reason == Pause.NO_ROUTE }
            assertEquals(Pause.NO_ROUTE, result.reason)
            assertNull(result.instruction)
        } finally {
            owner.stop {}
            released.await()
        }
    }

    @Test fun returnToStartOfLegCannotKeepStaleHalfwayDistance() = journey { plan ->
        val owner = TripCoordinator("reverse", plan, control, { clock }, { true })
        try {
            owner.observe("C")
            val initial = owner.state.first { it.stage == Stage.GUIDING }.nextDistanceM!!
            val c = fixes.getValue("C")
            val a = fixes.getValue("A")
            clock += 1_000_000_000L
            owner.location(clock, c.latitude, (a.longitude + c.longitude) / 2, 2.0,
                speed = 15.0, course = Math.PI / 2)
            assertEquals(initial / 2, owner.state.value.nextDistanceM!!, 1e-4)
            owner.observe("C", 1)
            assertEquals(Stage.PAUSED, owner.state.value.stage)
            assertNull(owner.state.value.nextDistanceM)
            owner.observe("C", 2)
            assertEquals(initial, owner.state.value.nextDistanceM!!, 1e-6)
        } finally {
            owner.stop {}
            released.await()
        }
    }

    @Test fun singleDestinationFixCannotEndTripOrLeaveAnOldTurnVisible() = journey { plan ->
        val owner = TripCoordinator("destination", plan, control, { clock }, { true })
        try {
            owner.observe("C")
            owner.state.first { it.stage == Stage.GUIDING }
            owner.observe("A", 1)
            assertEquals(Stage.PAUSED, owner.state.value.stage)
            assertNull(owner.state.value.instruction)
            assertNull(owner.state.value.nextDistanceM)
            assertFalse(owner.totals(clock).arrived)
            owner.observe("C")
            assertEquals(Stage.GUIDING, owner.state.value.stage)
            owner.observe("A", 2)
            assertFalse(owner.totals(clock).arrived)
            owner.observe("A", 1)
            assertTrue(owner.totals(clock).arrived)
        } finally {
            owner.stop {}
            released.await()
        }
    }

    @Test fun guidanceLaunchFailureBeforeServiceAttachmentRemainsVisibleUntilDismissed() = journey { plan ->
        val trips = TripController()
        val id = requireNotNull(trips.startGuidance(plan, true, control, { clock }) { Access.READY })
        trips.stop(id, failed = true)
        assertEquals(Phase.BROWSE, trips.state.value.phase)
        assertTrue(trips.state.value.failed)
        assertFalse(trips.attach(id) { fail("Late attachment") })
        trips.dismissLaunchFailure()
        assertEquals(TripState(), trips.state.value)
    }

    @Test fun losingAccessRecordsAnInterruptionExactlyOnce() = journey { plan ->
        val trips = TripController()
        val id = requireNotNull(trips.startGuidance(plan, true, control, { clock }) { Access.READY })
        val owner = requireNotNull(trips.activeTrip(id))
        val receipts = mutableListOf<String>()
        assertTrue(trips.attach(id) { receipts.add(owner.totals(clock).endReason) })
        owner.observe("C")
        owner.state.first { it.stage == Stage.GUIDING }
        assertFalse(trips.checkAccess(id, Access.DISABLED))
        trips.stop(id)
        assertEquals(listOf("Interrupted"), receipts)
        assertEquals(TripState(), trips.state.value)
    }

    @Test fun stopCleanupPreservesArrivalAndPlannedDistance() = journey { plan ->
        val owner = TripCoordinator("history", plan, control, { clock }, { true })
        owner.observe("C")
        owner.state.first { it.stage == Stage.GUIDING }
        owner.observe("A")
        val expected = owner.totals(clock)
        assertTrue(expected.arrived)
        assertEquals("Arrived", expected.endReason)
        assertNotNull(expected.routeM)
        var captured: TripCoordinator.Totals? = null
        owner.stop { captured = owner.totals(clock) }
        released.await()
        assertEquals(expected, captured)
        assertEquals(Stage.STOPPED, owner.state.value.stage)
        assertNull(owner.state.value.lastFix)
    }
}
