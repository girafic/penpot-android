package io.github.girafic.viewerforpenpot

import io.github.girafic.viewerforpenpot.model.Board
import io.github.girafic.viewerforpenpot.model.PenpotPage
import io.github.girafic.viewerforpenpot.model.PrototypeAnimation
import io.github.girafic.viewerforpenpot.model.ShapeInteraction
import io.github.girafic.viewerforpenpot.net.PenpotJson
import io.github.girafic.viewerforpenpot.prototype.PrototypeAction
import io.github.girafic.viewerforpenpot.prototype.PrototypeModel
import io.github.girafic.viewerforpenpot.prototype.PrototypeTransition
import io.github.girafic.viewerforpenpot.prototype.PrototypeZoom
import io.github.girafic.viewerforpenpot.svg.Pt
import io.github.girafic.viewerforpenpot.svg.Rect
import io.github.girafic.viewerforpenpot.svg.Size
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Ported from the iOS app's `PrototypeModelTests` and `PrototypeOverlayTests`. */
class PrototypeModelTest {
    private val root = Board.ROOT_FRAME_ID

    private fun page(json: String) = PenpotPage.decode(PenpotJson.parseToJsonElement(json))

    /**
     * "Home" holds a button group with an interaction (its rect and label have none), a rect
     * covered by a later sibling text, a fill-less nested board with a hotspot, a hidden rect
     * and a link; it goes to "Next" after a delay.
     */
    private fun model() = PrototypeModel("page-1", page("""
        {"id": "page-1", "name": "Flows",
         "flows": {"f1": {"id": "f1", "name": "Onboarding", "startingFrame": "next"},
                   "f0": {"id": "f0", "name": "Checkout", "startingFrame": "home"}},
         "objects": {
           "$root": {"id": "$root", "type": "frame", "shapes": ["home", "next"],
                     "selrect": {"x": 0, "y": 0, "width": 0.01, "height": 0.01}},
           "home": {"id": "home", "name": "Home", "type": "frame", "parentId": "$root", "frameId": "$root",
                    "fills": [{"fillColor": "#ffffff"}], "shapes": ["button", "covered", "cover", "inner", "ghost", "link"],
                    "selrect": {"x": 100, "y": 100, "width": 400, "height": 800},
                    "interactions": [{"eventType": "after-delay", "actionType": "navigate", "destination": "next", "delay": 2000}]},
           "button": {"id": "button", "type": "group", "parentId": "home", "frameId": "home", "shapes": ["button-bg", "button-label"],
                      "selrect": {"x": 120, "y": 700, "width": 360, "height": 60},
                      "interactions": [{"eventType": "click", "actionType": "navigate", "destination": "next", "preserveScroll": true,
                                        "animation": {"animationType": "push", "direction": "left", "duration": 450, "easing": "ease-in-out"}}]},
           "button-bg": {"id": "button-bg", "type": "rect", "parentId": "button", "frameId": "home",
                         "selrect": {"x": 120, "y": 700, "width": 360, "height": 60}},
           "button-label": {"id": "button-label", "type": "text", "parentId": "button", "frameId": "home",
                            "selrect": {"x": 200, "y": 715, "width": 200, "height": 30}},
           "covered": {"id": "covered", "type": "rect", "parentId": "home", "frameId": "home",
                       "selrect": {"x": 120, "y": 200, "width": 200, "height": 100}, "interactions": [{"actionType": "prev-screen"}]},
           "cover": {"id": "cover", "type": "text", "parentId": "home", "frameId": "home",
                     "selrect": {"x": 120, "y": 200, "width": 100, "height": 100}},
           "inner": {"id": "inner", "type": "frame", "parentId": "home", "frameId": "home", "shapes": ["chip"],
                     "selrect": {"x": 120, "y": 400, "width": 360, "height": 200}},
           "chip": {"id": "chip", "type": "rect", "parentId": "inner", "frameId": "inner",
                    "selrect": {"x": 140, "y": 420, "width": 80, "height": 40},
                    "interactions": [{"eventType": "mouse-press", "actionType": "open-overlay", "destination": "next"}]},
           "ghost": {"id": "ghost", "type": "rect", "parentId": "home", "frameId": "home", "hidden": true,
                     "selrect": {"x": 300, "y": 120, "width": 100, "height": 50},
                     "interactions": [{"eventType": "click", "actionType": "prev-screen"}]},
           "link": {"id": "link", "type": "text", "parentId": "home", "frameId": "home",
                    "selrect": {"x": 400, "y": 850, "width": 80, "height": 30},
                    "interactions": [{"eventType": "mouse-enter", "actionType": "navigate", "destination": "next"},
                                     {"eventType": "click", "actionType": "open-url", "url": "penpot.app"}]},
           "next": {"id": "next", "name": "Next", "type": "frame", "parentId": "$root", "frameId": "$root", "fills": [],
                    "selrect": {"x": 600, "y": 100, "width": 400, "height": 800}}}}
    """))

    @Test
    fun decodesInteractionsAsPenpotExportsThem() {
        val page = model().page
        val button = page.objects["button"]!!.interactions!!.first()
        assertEquals("click", button.eventType)
        assertEquals("next", button.destination)
        assertEquals(true, button.preserveScroll)
        assertEquals("push", button.animation?.animationType)
        assertEquals(450.0, button.animation?.duration)
        assertEquals(2000.0, page.objects["home"]?.interactions?.first()?.delay)
        assertTrue(page.objects["home"]!!.hasFills)
        assertFalse(page.objects["next"]!!.hasFills)
    }

    /** The label is on top, but neither it nor its rect has an interaction: the group's runs. */
    @Test
    fun tapOnAButtonsLabelRunsTheGroupsInteraction() {
        val hit = model().tap(Pt(150.0, 630.0), "home")
        assertEquals("button", hit?.shapeID)
        assertEquals("next", hit?.interactions?.first()?.destination)
    }

    /** A sibling painted over a shape takes the tap: only the uncovered part runs. */
    @Test
    fun aCoveringSiblingSwallowsTheTap() {
        val model = model()
        assertNull(model.tap(Pt(50.0, 150.0), "home"))
        assertEquals("prev-screen", model.tap(Pt(170.0, 150.0), "home")?.interactions?.first()?.actionType)
    }

    /** A board without a fill takes no tap, its children do; a mouse-press counts. */
    @Test
    fun shapesInAFillLessNestedBoardTakeTaps() {
        val model = model()
        assertEquals("open-overlay", model.tap(Pt(60.0, 340.0), "home")?.interactions?.first()?.actionType)
        assertNull(model.tap(Pt(300.0, 450.0), "home"))
    }

    @Test
    fun hiddenShapesAndHoverEventsDontRun() {
        val model = model()
        assertNull(model.tap(Pt(250.0, 40.0), "home"))
        assertEquals(listOf("open-url"), model.tap(Pt(320.0, 760.0), "home")?.interactions?.map { it.actionType })
        assertNull(model.tap(Pt(450.0, 10.0), "home"))
    }

    @Test
    fun hotspotsAreInTheBoardsCoordinates() {
        val hotspots = model().hotspots("home")
        assertTrue(Rect(20.0, 600.0, 360.0, 60.0) in hotspots)
        assertTrue(Rect(20.0, 100.0, 200.0, 100.0) in hotspots)
        assertFalse(Rect(200.0, 20.0, 100.0, 50.0) in hotspots, "hidden")
    }

    @Test
    fun delaysDestinationsAndStart() {
        val model = model()
        assertEquals(listOf(2000.0), model.delayedInteractions("home").map { it.second.delay })
        assertEquals(listOf("home"), model.delayedInteractions("home").map { it.first })
        assertEquals(listOf("next"), model.destinations("home"))
        assertEquals(listOf("Checkout", "Onboarding"), model.flows.map { it.name })
        assertEquals("next", model.startBoard("next"))
        assertEquals("home", model.startBoard(null), "the first flow by name")
        assertEquals("next", model.startBoard("button"), "not a board: the viewer's first")
        assertEquals(400.0, model.board("next")?.selrect?.width)
        assertNull(model.board("button"))
    }

    /**
     * Every board hidden in the view mode: Penpot's viewer shows "No boards found on the page.",
     * whatever is asked for (a flow, the board played from).
     */
    @Test
    fun nothingPlaysWhenEveryBoardIsHiddenInTheViewer() {
        val objects = """
            "objects": {
              "$root": {"id": "$root", "type": "frame", "shapes": ["menu", "detail"]},
              "menu": {"id": "menu", "type": "frame", "parentId": "$root", "hideInViewer": true,
                       "selrect": {"x": 0, "y": 0, "width": 390, "height": 844}},
              "detail": {"id": "detail", "type": "frame", "parentId": "$root", "hideInViewer": true,
                         "selrect": {"x": 500, "y": 0, "width": 390, "height": 844}}}
        """
        val model = PrototypeModel("page-1", page("""{"id": "page-1", "flows": {"f": {"id": "f", "name": "Order", "startingFrame": "menu"}}, $objects}"""))
        assertTrue(model.viewerBoards.isEmpty())
        assertNull(model.startBoard(null), "the flow's start is hidden")
        assertNull(model.startBoard("detail"), "the board played from is hidden")
        assertNull(model.viewerBoard("detail"), "a link goes nowhere")
    }

    /**
     * One board shown in the view mode: links to the hidden ones, a hidden flow start and a
     * hidden board played from all lead to it, as Penpot's `go-to-frame` falls back to index 0.
     */
    @Test
    fun hiddenBoardsLeadToTheViewersFirstBoard() {
        val model = PrototypeModel("page-1", page("""
            {"id": "page-1", "flows": {"f": {"id": "f", "name": "Order", "startingFrame": "detail"}},
             "objects": {
              "$root": {"id": "$root", "type": "frame", "shapes": ["menu", "detail"]},
              "menu": {"id": "menu", "type": "frame", "parentId": "$root",
                       "selrect": {"x": 0, "y": 0, "width": 390, "height": 844}},
              "detail": {"id": "detail", "type": "frame", "parentId": "$root", "hideInViewer": true,
                         "selrect": {"x": 500, "y": 0, "width": 390, "height": 844}}}}
        """))
        assertEquals(listOf("menu"), model.viewerBoards)
        assertEquals("menu", model.startBoard(null))
        assertEquals("menu", model.startBoard("detail"))
        assertEquals("menu", model.startBoard("menu"))
        assertEquals("menu", model.viewerBoard("detail"))
        assertNotNull(model.board("detail"), "an overlay still opens it")
    }

    @Test
    fun actions() {
        assertEquals(PrototypeAction.Back, PrototypeAction.of(ShapeInteraction(actionType = "prev-screen")))
        assertEquals(PrototypeAction.ToggleOverlay("x"), PrototypeAction.of(ShapeInteraction(actionType = "toggle-overlay", destination = "x")))
        assertEquals(PrototypeAction.OpenOverlay("x"), PrototypeAction.of(ShapeInteraction(actionType = "open-overlay", destination = "x")))
        assertEquals(PrototypeAction.None, PrototypeAction.of(ShapeInteraction(actionType = "open-overlay")))
        assertEquals(PrototypeAction.CloseOverlay, PrototypeAction.of(ShapeInteraction(actionType = "close-overlay")))
        assertEquals(PrototypeAction.None, PrototypeAction.of(ShapeInteraction(actionType = "navigate")))
        assertEquals(PrototypeAction.OpenURL("https://penpot.app"), PrototypeAction.of(ShapeInteraction(actionType = "open-url", url = "penpot.app")))
        assertEquals(PrototypeAction.OpenURL("http://x.test/a"), PrototypeAction.of(ShapeInteraction(actionType = "open-url", url = "http://x.test/a")))
        assertEquals(PrototypeAction.OpenURL("mailto:hi@x.test"), PrototypeAction.of(ShapeInteraction(actionType = "open-url", url = "mailto:hi@x.test")))
        assertEquals(PrototypeAction.None, PrototypeAction.of(ShapeInteraction(actionType = "open-url", url = " ")))
    }

    private fun transition(type: String, direction: String? = null, way: String? = null, offset: Boolean? = null) =
        PrototypeTransition.of(PrototypeAnimation(type, 400.0, "ease-out", direction, way, offset))

    @Test
    fun transitions() {
        // Push left: the new board comes in from the right, the old one leaves to the left.
        val push = transition("push", "left").motion
        assertEquals(Pt(1.0, 0.0), push.newFrom)
        assertEquals(Pt(-1.0, 0.0), push.oldTo)
        assertEquals(0.4, transition("push").duration)
        // Slide in up with the offset effect: the old board drifts a fifth up and fades.
        val slideIn = transition("slide", "up", "in", true).motion
        assertEquals(Pt(-0.0, 1.0), slideIn.newFrom)
        assertEquals(-0.2, slideIn.oldTo.y, 0.0001)
        assertEquals(0.0, slideIn.oldAlphaTo)
        // Slide out right: the old board, on top, leaves to the right.
        val slideOut = transition("slide", "right", "out").motion
        assertTrue(slideOut.oldOnTop)
        assertEquals(Pt(1.0, 0.0), slideOut.oldTo)
        assertEquals(Pt.zero, slideOut.newFrom)
        assertEquals(PrototypeTransition.Kind.Dissolve, transition("cube").kind)
        assertEquals(0.0, transition("dissolve").motion.newAlphaFrom)
        assertEquals(PrototypeTransition.instant, PrototypeTransition.of(null))
        assertEquals(Pt(0.42, 0.0), PrototypeTransition.controlPoints("ease-in-out").first)
        assertEquals(Pt(0.25, 0.1), PrototypeTransition.controlPoints("ease").first)
    }

    /** Penpot's fit is the smaller ratio, its fill the larger one. */
    @Test
    fun zoomStyles() {
        val board = Size(400.0, 1600.0)
        val screen = Size(400.0, 800.0)
        assertEquals(0.5, PrototypeZoom.Fit.scale(board, screen))
        assertEquals(1.0, PrototypeZoom.Fill.scale(board, screen))
        assertEquals(1.0, PrototypeZoom.Actual.scale(board, screen))
    }

    // Overlays and fixed shapes

    private fun overlays() = PrototypeModel("p", page("""
        {"id": "p", "name": "Page", "objects": {
          "$root": {"id": "$root", "type": "frame", "shapes": ["screen", "menu", "tip"],
                    "selrect": {"x": 0, "y": 0, "width": 0.01, "height": 0.01}},
          "screen": {"id": "screen", "type": "frame", "parentId": "$root", "frameId": "$root", "fills": [{}],
                     "shapes": ["menu-button", "info", "group", "nav"], "selrect": {"x": 0, "y": 0, "width": 400, "height": 2000}},
          "menu-button": {"id": "menu-button", "type": "rect", "parentId": "screen", "frameId": "screen",
                          "selrect": {"x": 20, "y": 40, "width": 40, "height": 40},
                          "interactions": [{"eventType": "click", "actionType": "open-overlay", "destination": "menu",
                                            "overlayPosType": "manual", "overlayPosition": {"x": 10, "y": 90},
                                            "closeClickOutside": true, "backgroundOverlay": true,
                                            "animation": {"animationType": "slide", "direction": "left", "duration": 300, "easing": "ease-out"}}]},
          "info": {"id": "info", "type": "rect", "parentId": "screen", "frameId": "screen",
                   "selrect": {"x": 300, "y": 700, "width": 80, "height": 40},
                   "interactions": [{"eventType": "click", "actionType": "toggle-overlay", "destination": "tip",
                                     "overlayPosType": "bottom-center", "positionRelativeTo": "info"}]},
          "group": {"id": "group", "type": "group", "parentId": "screen", "frameId": "screen", "shapes": ["grouped"],
                    "selrect": {"x": 0, "y": 300, "width": 50, "height": 50}},
          "grouped": {"id": "grouped", "type": "rect", "parentId": "group", "frameId": "screen", "fixedScroll": true,
                      "selrect": {"x": 0, "y": 300, "width": 50, "height": 50}},
          "nav": {"id": "nav", "type": "rect", "parentId": "screen", "frameId": "screen", "fixedScroll": true,
                  "selrect": {"x": 0, "y": 740, "width": 400, "height": 60},
                  "interactions": [{"eventType": "click", "actionType": "navigate", "destination": "menu"}]},
          "menu": {"id": "menu", "type": "frame", "parentId": "$root", "frameId": "$root", "fills": [{}], "shapes": ["close"],
                   "selrect": {"x": 500, "y": 0, "width": 300, "height": 400}},
          "close": {"id": "close", "type": "rect", "parentId": "menu", "frameId": "menu",
                    "selrect": {"x": 510, "y": 10, "width": 30, "height": 30},
                    "interactions": [{"eventType": "click", "actionType": "close-overlay"}]},
          "tip": {"id": "tip", "type": "frame", "parentId": "$root", "frameId": "$root", "fills": [{}],
                  "selrect": {"x": 900, "y": 0, "width": 120, "height": 60}}}}
    """))

    private fun PrototypeModel.interaction(shape: String) = page.objects[shape]!!.interactions!!.first()

    @Test
    fun overlayPositions() {
        val model = overlays()
        // A manual position counts from the board the overlay opens on.
        assertEquals(Rect(10.0, 90.0, 300.0, 400.0), model.overlayFrame(model.interaction("menu-button"), "menu-button", "screen"))
        // Bottom centre of the info rect for a 120×60 overlay.
        assertEquals(Rect(280.0, 680.0, 120.0, 60.0), model.overlayFrame(model.interaction("info"), "info", "screen"))
        // Nothing to place against: centred on the board.
        assertEquals(Rect(50.0, 800.0, 300.0, 400.0),
            model.overlayFrame(ShapeInteraction(actionType = "open-overlay", destination = "menu"), "info", "screen"))
        // From inside another overlay: counted from that one's position.
        assertEquals(Pt(285.0, 687.0), model.overlayFrame(model.interaction("info"), "info", "screen", Pt(5.0, 7.0), true)?.origin)
    }

    @Test
    fun closeWithoutDestinationClosesTheOverlayItIsIn() {
        val model = overlays()
        assertEquals("menu", model.closeTarget(model.interaction("close"), "close", listOf("tip", "menu")))
        assertEquals("tip", model.closeTarget(ShapeInteraction(actionType = "close-overlay", destination = "tip"), "close", listOf("menu")))
        assertEquals(setOf("menu", "tip"), model.destinations("screen").toSet())
    }

    /** Slide left: in from the right edge of the screen; toggled off, back the way it came. */
    @Test
    fun overlaySlidesFromTheScreenEdge() {
        val open = PrototypeTransition.of(PrototypeAnimation("slide", 300.0, "ease-out", "left", null, null))
        val frame = Rect(10.0, 90.0, 300.0, 400.0)
        val screen = Rect(0.0, 100.0, 400.0, 800.0)
        assertEquals(Pt(400.0, 90.0), open.overlayStart(frame, screen).first)
        assertEquals(Pt(400.0, 90.0), open.inverted.overlayEnd(frame, screen).first)
        val up = PrototypeTransition.of(PrototypeAnimation("slide", 300.0, null, "up", null, null))
        assertEquals(Pt(10.0, 900.0), up.overlayStart(frame, screen).first)
        assertEquals(Pt(10.0, -300.0), up.overlayEnd(frame, screen).first)
        val fade = PrototypeTransition.of(PrototypeAnimation("dissolve", 200.0, null, null, null, null))
        assertEquals(0.0, fade.overlayStart(frame, screen).second)
        assertEquals(frame.origin, fade.overlayEnd(frame, screen).first)
    }

    @Test
    fun fixedShapes() {
        val model = overlays()
        // Only a frame's direct children are fixed.
        assertEquals(listOf("nav"), model.fixedShapes("screen"))
        // Scrolled 500 down, the tab bar shows 500 further down and takes the tap there.
        val scroll = Pt(0.0, 500.0)
        assertEquals("nav", model.tap(Pt(200.0, 1270.0), "screen", scroll)?.shapeID)
        assertNull(model.tap(Pt(200.0, 770.0), "screen", scroll))
        assertEquals("nav", model.tap(Pt(200.0, 770.0), "screen")?.shapeID)
        assertTrue(Rect(0.0, 1240.0, 400.0, 60.0) in model.hotspots("screen", scroll))
        // An overlay placed against a fixed shape stays put too.
        assertTrue(model.isFixedSource(ShapeInteraction(actionType = "open-overlay", destination = "tip", overlayPosType = "manual"), "nav"))
        assertFalse(model.isFixedSource(model.interaction("info"), "info"))
    }
}
