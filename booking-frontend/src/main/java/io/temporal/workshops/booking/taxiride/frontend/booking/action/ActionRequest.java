package io.temporal.workshops.booking.taxiride.frontend.booking.action;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Optional input of an action: {@code driverId} for {@code ASSIGN_DRIVER}, {@code reason} for {@code CANCEL}.
 */
@JsonInclude(JsonInclude.Include.NON_DEFAULT)
@JsonIgnoreProperties(ignoreUnknown = true)
record ActionRequest(String driverId, String reason) {
    static final ActionRequest EMPTY = new ActionRequest(null, null);
}
