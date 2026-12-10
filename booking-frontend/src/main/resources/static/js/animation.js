// Shared by the pages' Alpine components; the keyframes themselves live in app.css.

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
