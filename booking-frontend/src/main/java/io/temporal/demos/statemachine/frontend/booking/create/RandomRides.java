package io.temporal.demos.statemachine.frontend.booking.create;

import java.util.List;
import java.util.random.RandomGenerator;

/**
 * Customers and addresses of made-up rides: the single source for the "New booking" form, which draws its own ride in
 * the browser, and for the random bookings started from the list.
 */
final class RandomRides {
    static final List<String> CUSTOMERS = List.of(
            "Alice Martin", "Bob Durand", "Chloe Bernard", "David Petit", "Emma Robert",
            "Felix Richard", "Grace Moreau", "Hugo Laurent", "Ines Simon", "Jules Michel");

    static final List<String> ADDRESSES = List.of(
            "Central Station", "Airport Terminal 2", "City Hall", "Convention Center", "Old Harbour",
            "University Campus", "Grand Hotel", "Riverside Park", "Business District", "Opera House");

    /** A customer going from one address to another. */
    record Ride(String customerName, String pickupAddress, String dropoffAddress) {
    }

    private RandomRides() {
    }

    /** Draws a random customer and two different addresses. */
    static Ride pick(RandomGenerator random) {
        var customerName = CUSTOMERS.get(random.nextInt(CUSTOMERS.size()));
        var pickupIndex = random.nextInt(ADDRESSES.size());
        // A ride that ends where it starts would look like a bug on screen: draw among the other addresses only, by
        // skipping over the pickup's index.
        var dropoffIndex = random.nextInt(ADDRESSES.size() - 1);
        if (dropoffIndex >= pickupIndex) {
            dropoffIndex++;
        }
        return new Ride(customerName, ADDRESSES.get(pickupIndex), ADDRESSES.get(dropoffIndex));
    }
}
