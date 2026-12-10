package io.temporal.demos.statemachine.frontend.booking.action;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;

/**
 * Body of the driver ETA Signal sent from the detail page. Any value is relayed as-is, negative included: the
 * workflow decides whether to use it.
 *
 * @param minutes how many minutes away the driver says they are
 */
@JsonInclude(JsonInclude.Include.NON_DEFAULT)
@JsonIgnoreProperties(ignoreUnknown = true)
record DriverEtaRequest(
        // Jackson 3 refuses a missing or null primitive by default: AS_EMPTY reads it as 0, like any missing field.
        @JsonSetter(nulls = Nulls.AS_EMPTY) int minutes) {
}
