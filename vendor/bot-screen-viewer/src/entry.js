// The page Luna loads to show a bot's screen (adapted from Giton22/kyllene PR #319, MIT).
//
// The app holds the session: it asks the gateway for a ticket and hands the page the address of the display
// stream. The page draws the screen and sends what the user does; the gateway decides what reaches the bot. The
// page never sees the gateway's credentials, only the single-use ticket.
//
// The app and the page talk in two directions:
//   - app to page: window.lunaBotScreen.setViewOnly / sendKey / paste / focus / disconnect / setZoom
//   - page to app: a navigation to luna-screen://bot?state=..., which the app intercepts and blocks.
//
// The page is served from a file:// address, so it has no origin of its own: the gateway accepts a viewer
// without one, and a file:// document is a secure context, which noVNC needs.

import RFB from './core/rfb.js';
import { initLogging } from './core/util/logging.js';

// Warnings and errors only: the app logs what the page prints, and a screen that works has nothing to say.
initLogging('warn');

const params = new URLSearchParams(window.location.search);
if (!params.get('ws')) {
    // A file: address has no query of its own: the app passes the address in the fragment.
    const fragment = window.location.hash.replace(/^#/, '');
    if (fragment) new URLSearchParams(fragment).forEach((value, key) => params.set(key, value));
}
const socketUrl = params.get('ws');
const viewOnly = params.get('viewOnly') === '1';

// noVNC draws into a canvas of its own inside the element it is given, so that element is a container: a canvas
// inside a canvas is never painted.
const container = document.getElementById('screen');
let rfb = null;
let connected = false;

/** How much bigger the screen is than the page: 1 is the whole screen. */
let zoom = 1;
/** The zoom the app asked for, kept until the screen is there to show it in. */
let wantedZoom = 1;
/** Whether the user may drive the screen, as the app last said; kept until the screen is there. */
let wantedViewOnly = viewOnly;
/** The furthest the view may be zoomed in. */
const MAX_ZOOM = 8;
/** X11's Control_L and the letter v: Ctrl+V after a paste. */
const XK_CONTROL_L = 0xffe3;
const XK_V = 0x0076;

/**
 * Tells the app how the screen is doing. The page can't call the app, so it asks for an address of its own and
 * the app reads the answer out of it. The reason is one of a few codes the app knows, never a sentence.
 */
function report(state, reason) {
    const target = 'luna-screen://bot?state=' + encodeURIComponent(state);
    window.location.href = reason ? target + '&reason=' + encodeURIComponent(reason) : target;
}

/** Tells the app how far the screen is zoomed, so its buttons say the same. */
function reportZoom() {
    window.location.href = 'luna-screen://bot?state=zoom&zoom=' + encodeURIComponent(zoom.toFixed(2));
}

/**
 * Looks at a part of the screen and draws it larger. The screen itself isn't scaled up, so the pixel under the
 * user's finger is still the pixel the bot's screen has.
 */
function applyZoom(factor) {
    const value = Math.min(Math.max(factor, 1), MAX_ZOOM);
    wantedZoom = value;
    if (!rfb) return;
    rfb.zoom = value;
    zoom = rfb.zoom;
    // A drag moves the picture while the view is closer than the whole screen, and the bot's mouse while not.
    rfb.dragViewport = zoom > 1;
}

window.lunaBotScreen = {
    /** Whether the user may drive the screen. The gateway decides; this keeps the page honest. */
    setViewOnly(value) {
        wantedViewOnly = !!value;
        if (rfb) rfb.viewOnly = wantedViewOnly;
    },
    /** A key on the bot's screen: the app maps what the user typed to a keysym. */
    sendKey(keysym, down) {
        if (rfb && connected && !wantedViewOnly) rfb.sendKey(keysym, 0, !!down);
    },
    /**
     * Puts [text] on the bot's clipboard and presses Ctrl+V there. The clipboard message goes first on the same
     * ordered stream, so the bot's app reads the new text. Only while the user holds the screen: the gateway drops
     * a watcher's clipboard anyway.
     */
    paste(text) {
        if (!rfb || !connected || wantedViewOnly || typeof text !== 'string' || !text) return;
        rfb.clipboardPasteFrom(text);
        window.setTimeout(() => {
            if (!rfb || !connected || wantedViewOnly) return;
            rfb.sendKey(XK_CONTROL_L, 'ControlLeft', true);
            rfb.sendKey(XK_V, 'KeyV', true);
            rfb.sendKey(XK_V, 'KeyV', false);
            rfb.sendKey(XK_CONTROL_L, 'ControlLeft', false);
        }, 250);
    },
    /** Gives the keyboard to the screen, so the page takes what the user types. */
    focus() {
        if (rfb) rfb.focus();
    },
    /** Closes the stream to the screen, cleanly: the gateway then hands the screen back if this viewer held it. */
    disconnect() {
        if (rfb) rfb.disconnect();
    },
    /** How much of the screen there is to look at: 1 is the whole screen. */
    setZoom(factor) {
        applyZoom(factor);
    },
};

// The pinch. noVNC turns a pinch into Ctrl and the mouse wheel, which zooms the program on the other end rather
// than the picture. The container sees the gesture before the canvas: it takes the pinch and stops it there.
const gesture = { pinch: 0, zoom: 1 };

function gestureType(event) {
    return (event.detail && event.detail.type) || '';
}

container.addEventListener('gesturestart', (event) => {
    if (gestureType(event) !== 'pinch') return;
    gesture.pinch = Math.hypot(event.detail.magnitudeX, event.detail.magnitudeY);
    gesture.zoom = zoom;
    event.stopPropagation();
}, true);

container.addEventListener('gesturemove', (event) => {
    if (gestureType(event) !== 'pinch') return;
    const distance = Math.hypot(event.detail.magnitudeX, event.detail.magnitudeY);
    if (gesture.pinch > 0) applyZoom(gesture.zoom * distance / gesture.pinch);
    event.stopPropagation();
}, true);

container.addEventListener('gestureend', (event) => {
    if (gestureType(event) !== 'pinch') return;
    event.stopPropagation();
    reportZoom();
}, true);

// A page that breaks before it connects would leave the app waiting for a screen that never comes.
window.addEventListener('error', () => {
    if (!connected) report('failed', 'error');
});

if (socketUrl) {
    rfb = new RFB(container, socketUrl, { shared: true });
    rfb.viewOnly = wantedViewOnly;
    // No colour of the page's own around the picture: what shows there is the app's, behind the page.
    rfb.background = 'transparent';
    // The screen is a fixed size on the host; the page shows all of it, scaled to fit.
    rfb.scaleViewport = true;
    rfb.resizeSession = false;
    applyZoom(wantedZoom);
    rfb.addEventListener('connect', () => {
        connected = true;
        report('connected');
    });
    rfb.addEventListener('disconnect', (event) => {
        const clean = !!(event.detail && event.detail.clean);
        connected = false;
        report(clean ? 'closed' : 'failed', 'closed');
    });
    rfb.addEventListener('securityfailure', () => report('failed', 'refused'));
} else {
    report('failed', 'no-address');
}
