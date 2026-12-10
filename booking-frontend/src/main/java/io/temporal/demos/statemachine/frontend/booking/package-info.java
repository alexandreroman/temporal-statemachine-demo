/**
 * Groups the booking use cases by feature (create, list, detail, action, feedback) and holds what they share.
 *
 * <p>The records exchanged by the JSON endpoints of these packages use the same Jackson annotations as the Temporal
 * payloads of booking-api: {@code NON_DEFAULT} leaves out {@code null}, {@code false}, {@code 0} and empty values, so
 * the pages treat a missing field as its default (an empty list, {@code false}...), and {@code ignoreUnknown} lets a
 * request carry fields this version does not know yet.
 */
package io.temporal.demos.statemachine.frontend.booking;
