package app.dsh.mobile.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.NestedScrollingChildHelper
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.dsh.mobile.data.ChatItem
import app.dsh.mobile.data.Ticks
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Loads the document that shows a card, for the dark or the light scheme and
 * with the app's colours under the plugin's theme token names. Null when the
 * computer cannot build one; throws when it cannot be reached.
 */
typealias CardLoader = suspend (card: ChatItem.Card, dark: Boolean, palette: Map<String, String>) -> String?

/** What the checklists on a chat's cards need from the app. */
interface Checklists {
    /** Keeps the card's ticks the same as the computer's until cancelled. */
    suspend fun follow(card: ChatItem.Card)

    /** The user ticked or unticked an item; null puts it back to how the card was written. */
    fun tick(card: ChatItem.Card, item: String, done: Boolean?)

    /** The ticks an older version kept by the item's number, given once. */
    fun takeNumbered(card: ChatItem.Card): Map<Int, Boolean>

    object None : Checklists {
        override suspend fun follow(card: ChatItem.Card) = Unit
        override fun tick(card: ChatItem.Card, item: String, done: Boolean?) = Unit
        override fun takeNumbered(card: ChatItem.Card) = emptyMap<Int, Boolean>()
    }
}

private sealed interface CardDocument {
    data object Loading : CardDocument
    data object Unsupported : CardDocument
    data object Failed : CardDocument
    data class Ready(val html: String) : CardDocument
}

/** The app's colours under the visualize plugin's theme token names, as CSS colours. */
internal fun Palette.cardTheme(): Map<String, String> = mapOf(
    "foreground" to text.css(),
    "muted-foreground" to muted.css(),
    "border" to line.css(),
    "card" to surface.css(),
    "primary" to accent.css(),
    "primary-foreground" to bg.css(),
)

private fun Color.css(): String = "#%06X".format(toArgb() and 0xFFFFFF)

/** A card's document, loaded again when the palette changes or [attempt] moves on. */
@Composable
private fun cardDocument(item: ChatItem.Card, load: CardLoader, attempt: Int): CardDocument {
    val palette = LocalPalette.current
    return produceState<CardDocument>(CardDocument.Loading, item.id, palette, attempt) {
        value = try {
            load(item, palette.dark, palette.cardTheme())?.let(CardDocument::Ready) ?: CardDocument.Unsupported
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            CardDocument.Failed
        }
    }.value
}

/** Heights the cards last took, in dp, so a card scrolled back into view opens at its size. */
private val heights = HashMap<String, Int>()

/**
 * A card in the chat. An inline card is drawn in place at the height of its
 * content; a page is a row that opens it over the whole screen. [ticks] are
 * the ones on its checklists. [fallback] stands in when the computer cannot
 * build the card's document.
 */
@Composable
fun CardRow(
    item: ChatItem.Card,
    load: CardLoader,
    ticks: Ticks,
    checklists: Checklists,
    onOpen: (ChatItem.Card) -> Unit,
    fallback: @Composable () -> Unit,
) {
    var attempt by remember(item.id) { mutableIntStateOf(0) }
    // A page loads when it is opened; its row needs no document.
    val document = if (item.page) null else cardDocument(item, load, attempt)
    if (document == CardDocument.Unsupported) return fallback()
    val shape = RoundedCornerShape(14.dp)
    Column(Modifier.fillMaxWidth().clip(shape).border(1.dp, Ink.Line, shape)) {
        Row(
            Modifier.fillMaxWidth().clickable(onClickLabel = "Open the card full screen") { onOpen(item) }.padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(item.title, color = if (item.page) Ink.Text else Ink.Muted, style = if (item.page) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (item.page) Text(item.summary ?: "Opens full screen", color = Ink.Muted, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Rounded.OpenInFull, null, tint = Ink.Faint, modifier = Modifier.size(16.dp))
        }
        when (document) {
            null, CardDocument.Unsupported -> Unit
            CardDocument.Loading -> Box(Modifier.fillMaxWidth().height((heights[item.id] ?: 56).dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Ink.Muted, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
            }
            CardDocument.Failed -> Text(
                "Can't load this card. Tap to try again.",
                color = Ink.Muted,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.fillMaxWidth().clickable { attempt++ }.padding(12.dp),
            )
            is CardDocument.Ready -> {
                var height by remember(item.id) { mutableIntStateOf(heights[item.id] ?: MIN_HEIGHT) }
                CardWeb(item, document.html, Modifier.fillMaxWidth().padding(horizontal = 10.dp).padding(bottom = 8.dp).height(height.dp), inList = true, ticks, checklists) { measured ->
                    height = measured
                    heights[item.id] = measured
                }
            }
        }
    }
}

/** One card over the whole screen, scrolling like a web page. */
@Composable
fun CardViewer(item: ChatItem.Card, load: CardLoader, ticks: Ticks, checklists: Checklists, onClose: () -> Unit) {
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val palette = LocalPalette.current
        val view = LocalView.current
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let { WindowCompat.getInsetsController(it, view).isAppearanceLightStatusBars = !palette.dark }
        }
        var attempt by remember { mutableIntStateOf(0) }
        val document = cardDocument(item, load, attempt)
        Column(Modifier.fillMaxSize().background(Ink.Bg).systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClickLabel = "Close the card", onClick = onClose), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Close, "Close the card", tint = Ink.Text, modifier = Modifier.size(22.dp))
                }
                Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                when (document) {
                    CardDocument.Loading -> CircularProgressIndicator(color = Ink.Muted, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                    CardDocument.Unsupported -> Text(
                        "The visualize plugin on your computer is too old to show cards on a phone.",
                        color = Ink.Muted,
                        modifier = Modifier.padding(24.dp),
                    )
                    CardDocument.Failed -> Text("Can't load this card. Tap to try again.", color = Ink.Muted, modifier = Modifier.clickable { attempt++ }.padding(24.dp))
                    is CardDocument.Ready -> CardWeb(item, document.html, Modifier.fillMaxSize().padding(horizontal = if (item.page) 0.dp else 12.dp), inList = false, ticks, checklists) {}
                }
            }
        }
    }
}

/**
 * The web view that draws one card document. The document is the agent's own
 * markup and script inside the plugin's frame, so the view gives it nothing:
 * no files, no storage, no navigation, and a bridge that takes a height and a
 * tick. The frame's own policy already cuts it off from the network.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun CardWeb(item: ChatItem.Card, html: String, modifier: Modifier, inList: Boolean, ticks: Ticks, checklists: Checklists, onHeight: (Int) -> Unit) {
    val report by rememberUpdatedState(onHeight)
    if (item.hasChecklist) {
        val owner = LocalLifecycleOwner.current
        LaunchedEffect(item.key, checklists, owner) { owner.repeatOnLifecycle(Lifecycle.State.STARTED) { checklists.follow(item) } }
    }
    AndroidView(
        factory = { context ->
            CardWebView(context, handsOffVertical = inList).apply {
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                overScrollMode = View.OVER_SCROLL_NEVER
                isVerticalScrollBarEnabled = !inList
                isHorizontalScrollBarEnabled = false
                settings.javaScriptEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.domStorageEnabled = false
                settings.javaScriptCanOpenWindowsAutomatically = false
                settings.setSupportMultipleWindows(false)
                settings.setGeolocationEnabled(false)
                val bridge = CardBridge(
                    onHeight = { measured -> if (inList) post { report(measured) } },
                    onTick = { name, done -> post { checklists.tick(item, name, done) } },
                )
                addJavascriptInterface(bridge, CardBridge.NAME)
                webViewClient = object : WebViewClient() {
                    override fun onPageCommitVisible(view: WebView, url: String?) = showTicks()

                    override fun onPageFinished(view: WebView, url: String?) {
                        view.evaluateJavascript(CardBridge.FIT, null)
                        showTicks()
                        if (item.hasChecklist) checklists.takeNumbered(item).takeIf { it.isNotEmpty() }?.let { view.evaluateJavascript(CardBridge.replay(it), null) }
                    }

                    /** A card never navigates. A link the user tapped opens in the browser; anything else goes nowhere. */
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        val target = request.url
                        if (request.hasGesture() && (target.scheme == "https" || target.scheme == "http")) {
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, target).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        }
                        return true
                    }
                }
            }
        },
        update = { view ->
            if (view.tag != html) {
                view.tag = html
                view.loadDataWithBaseURL("about:blank", CardBridge.listening(html), "text/html", "utf-8", null)
            }
            view.ticks = ticks
        },
        onRelease = WebView::destroy,
        // A web view paints past its own bounds while its page is taller than it; without this it covers what sits above.
        modifier = modifier.clipToBounds(),
    )
}

/**
 * What a card's page may call. The page's own script can call it too, with
 * anything, and off the main thread: each method checks what it is given.
 */
private class CardBridge(private val onHeight: (Int) -> Unit, private val onTick: (String, Boolean?) -> Unit) {
    /** The page's content height, in CSS pixels, which a web view lays out as dp. */
    @JavascriptInterface
    fun height(value: Double) {
        if (value.isFinite() && value >= 1) onHeight(value.coerceAtMost(MAX_HEIGHT.toDouble()).roundToInt())
    }

    /** The user ticked or unticked the checklist item with this text; [written] when that is how the card was written. */
    @JavascriptInterface
    fun tick(item: String?, done: Boolean, written: Boolean) {
        if (!item.isNullOrEmpty() && item.length <= MAX_ITEM_NAME) onTick(item, done.takeUnless { written })
    }

    companion object {
        const val NAME = "dshCardHost"

        /**
         * Fits the card to the view's width, then reports its height, now and
         * whenever either changes.
         *
         * A card is written for the chat column of a desktop. On a phone a
         * wide one runs off the side, or squeezes a row until its text is cut.
         * Such a card is laid out wider, at the first width where nothing
         * spills or is cut, and scaled down to the view. What is still cut on
         * the widest layout is the card's own doing and is left alone. A card
         * that fits is not touched.
         *
         * The height is the body's own: the frame's reporter sends the
         * document's scroll height, which never drops below the view's height,
         * so a card could not shrink.
         */
        const val FIT = """(function () {
  if (window.__dshCard) return;
  window.__dshCard = true;
  var html = document.documentElement, body = document.body;
  var STEPS = [0.92, 0.85, 0.78, 0.72, 0.66, 0.6, 0.55, 0.5];
  var queued = false;
  // Elements whose content is wider than their own box and that do not scroll it: text cut off or lying over a neighbour.
  function squeezed() {
    var found = [], all = body.getElementsByTagName('*');
    for (var i = 0; i < all.length; i++) {
      var el = all[i];
      if (el.clientWidth === 0 || el.scrollWidth <= el.clientWidth + 1) continue;
      // A drawing reports sizes for its own shapes that say nothing about layout, and a field scrolls its text itself.
      if (!(el instanceof HTMLElement) || el.tagName === 'INPUT' || el.tagName === 'TEXTAREA' || el.tagName === 'SELECT') continue;
      var flow = getComputedStyle(el).overflowX;
      if (flow !== 'auto' && flow !== 'scroll') found.push(el);
    }
    return found;
  }
  function spill() { return body.scrollWidth - body.clientWidth; }
  // The width of the view. Not the document's own: a web view widens that to hold content that runs off the side.
  function room() { return window.visualViewport ? visualViewport.width : html.clientWidth; }
  // Lays the body out as wide as it would be shown at this scale.
  function lay(scale) {
    body.style.transform = '';
    body.style.marginBottom = '';
    body.style.width = room() / scale + 'px';
  }
  function fit() {
    queued = false;
    var scale = 1;
    lay(1);
    if (spill() > 1 || squeezed().length > 0) {
      scale = STEPS[STEPS.length - 1];
      lay(scale);
      var given = squeezed(), most = Math.max(1, spill());
      for (var i = 0; i < STEPS.length - 1; i++) {
        lay(STEPS[i]);
        if (spill() <= most && squeezed().every(function (el) { return given.indexOf(el) >= 0; })) { scale = STEPS[i]; break; }
      }
      lay(scale);
    }
    if (scale < 1) {
      body.style.transformOrigin = '0 0';
      body.style.transform = 'scale(' + scale + ')';
      // A scaled box keeps its full height in the flow; take the difference back so nothing blank trails the card.
      body.style.marginBottom = -body.offsetHeight * (1 - scale) + 'px';
    } else body.style.width = '';
    try { $NAME.height(Math.ceil(body.getBoundingClientRect().height)); } catch (e) {}
  }
  function refit() {
    if (queued) return;
    queued = true;
    requestAnimationFrame(fit);
  }
  new ResizeObserver(refit).observe(body);
  addEventListener('resize', refit);
  if (window.visualViewport) visualViewport.addEventListener('resize', refit);
  fit();
})()"""

        /** The token the plugin puts on the messages of a document it builds for a phone. */
        private const val TOKEN = "native"

        /**
         * The document with an ear for its checklists. The plugin's own
         * script ticks an item and reports it to the window around the card,
         * which here is the page itself. In the head, so a tap on a page
         * still loading its fonts is not lost.
         */
        fun listening(html: String) = html.replaceFirst("<head>", """<head><script>addEventListener('message', function (event) {
  var data = event.data;
  if (!data || data.type !== 'dsh-visualize:tick' || data.token !== '$TOKEN') return;
  $NAME.tick(String(data.item), data.done === true, data.done === null);
});</script>""")

        /** Shows these ticks on the card, over what it was written with. */
        fun show(ticks: Ticks): String {
            val message = buildJsonObject {
                put("type", "dsh-visualize:ticks")
                put("token", TOKEN)
                put("ticks", buildJsonObject { ticks.forEach { (item, done) -> put(item, done) } })
            }
            return "postMessage($message, '*')"
        }

        /** Ticks the items with these numbers as the user would, so they go on by their text. */
        fun replay(numbered: Map<Int, Boolean>): String {
            val done = numbered.entries.joinToString(",", "{", "}") { (index, done) -> "\"$index\":$done" }
            return """(function (done) {
  var items = document.querySelectorAll('.viz-checklist li');
  for (var i in done) if (items[i] && items[i].classList.contains('done') !== done[i]) items[i].click();
})($done)"""
        }
    }
}

/**
 * A web view that, inside the chat list, takes the height of its content and
 * so never scrolls up or down itself. A vertical drag that starts on it is
 * handed to the list through nested scrolling; taps and sideways drags stay
 * with the page.
 */
private class CardWebView(context: Context, private val handsOffVertical: Boolean) : WebView(context) {
    private val nested = NestedScrollingChildHelper(this).apply { isNestedScrollingEnabled = true }
    private val config = ViewConfiguration.get(context)
    private val consumed = IntArray(2)
    private val inWindow = IntArray(2)
    private var startX = 0f
    private var startY = 0f
    private var lastY = 0f
    private var dragging = false
    private var sideways = false
    private var tracker: VelocityTracker? = null

    /** The ticks on the card's checklists. */
    var ticks: Ticks = emptyMap()
        set(value) {
            if (field == value) return
            field = value
            showTicks()
        }

    /** Hands the ticks to the page. A page still loading gets them again when it is there to take them. */
    fun showTicks() = evaluateJavascript(CardBridge.show(ticks), null)

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!handsOffVertical) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = event.rawX
                startY = event.rawY
                lastY = startY
                dragging = false
                sideways = false
                tracker?.recycle()
                tracker = VelocityTracker.obtain()
                nested.startNestedScroll(ViewCompat.SCROLL_AXIS_VERTICAL, ViewCompat.TYPE_TOUCH)
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && !sideways) {
                    val dx = abs(event.rawX - startX)
                    val dy = abs(event.rawY - startY)
                    if (dy > config.scaledTouchSlop && dy >= dx) {
                        dragging = true
                        lastY = event.rawY
                        // The page must not take the rest of this gesture for its own.
                        val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
                        super.onTouchEvent(cancel)
                        cancel.recycle()
                    } else if (dx > config.scaledTouchSlop) sideways = true
                }
                if (dragging) {
                    val delta = (lastY - event.rawY).toInt()
                    if (delta != 0) {
                        lastY -= delta
                        consumed[1] = 0
                        nested.dispatchNestedPreScroll(0, delta, consumed, inWindow, ViewCompat.TYPE_TOUCH)
                        nested.dispatchNestedScroll(0, 0, 0, delta - consumed[1], inWindow, ViewCompat.TYPE_TOUCH)
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                track(event)
                if (dragging && event.actionMasked == MotionEvent.ACTION_UP) tracker?.let { tracker ->
                    tracker.computeCurrentVelocity(1000, config.scaledMaximumFlingVelocity.toFloat())
                    val velocity = -tracker.yVelocity
                    if (abs(velocity) > config.scaledMinimumFlingVelocity && !nested.dispatchNestedPreFling(0f, velocity)) nested.dispatchNestedFling(0f, velocity, false)
                }
                nested.stopNestedScroll(ViewCompat.TYPE_TOUCH)
                tracker?.recycle()
                tracker = null
                val wasDragging = dragging
                dragging = false
                if (wasDragging) return true
            }
        }
        if (event.actionMasked != MotionEvent.ACTION_UP && event.actionMasked != MotionEvent.ACTION_CANCEL) track(event)
        return if (dragging) true else super.onTouchEvent(event)
    }

    /** Velocity is tracked in screen coordinates: the view moves with the list, so its own stay still. */
    private fun track(event: MotionEvent) {
        val onScreen = MotionEvent.obtain(event)
        onScreen.setLocation(event.rawX, event.rawY)
        tracker?.addMovement(onScreen)
        onScreen.recycle()
    }
}

/** A card shorter than this has not been measured yet. */
private const val MIN_HEIGHT = 8

/** No inline card is taller than this, whatever its page reports. */
private const val MAX_HEIGHT = 6000

/** The plugin cuts an item's text to less than this; anything longer is not its report. */
private const val MAX_ITEM_NAME = 128
