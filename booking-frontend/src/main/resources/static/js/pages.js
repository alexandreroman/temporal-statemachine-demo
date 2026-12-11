// Helpers shared by the pages' Alpine components; the keyframes themselves live in app.css.

/**
 * Plays the CSS animation that `className` sets on `el`, from the start, even while a previous run is still
 * playing: a class already present would not restart it. Reading offsetWidth forces a layout between the removal
 * and the addition, so the browser sees the class come back.
 */
function replayAnimation(el, className) {
    el.classList.remove(className);
    void el.offsetWidth;
    el.classList.add(className);
}

/**
 * Reads the message of an error answer. The JSON endpoints answer errors with a problem detail, but a proxy or the
 * servlet container may send something else, such as an HTML error page: the status stands in for it then. The
 * status code leads, since HTTP/2 has no status text and some proxies drop it.
 */
async function problemDetail(response) {
    const status = `${response.status} ${response.statusText}`.trim();
    try {
        const body = await response.json();
        return body.detail ?? status;
    } catch {
        return status;
    }
}

/** An ISO-8601 instant as a local time of day, or a dash for a missing one. */
function formatTime(iso) {
    return iso ? new Date(iso).toLocaleTimeString() : '—';
}
