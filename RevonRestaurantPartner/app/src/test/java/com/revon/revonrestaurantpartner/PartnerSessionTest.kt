package com.revon.revonrestaurantpartner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PartnerSessionTest {
    @Test fun sameOwnerGetsTheirRestaurant() =
        assertEquals("rest_1", PartnerSession.match("uid-a", "rest_1", "uid-a"))

    @Test fun anotherAccountGetsNothing() = assertNull(PartnerSession.match("uid-a", "rest_1", "uid-b"))

    @Test fun nothingSavedOrSignedOutGetsNothing() {
        assertNull(PartnerSession.match(null, null, "uid-a"))
        assertNull(PartnerSession.match("uid-a", null, "uid-a"))
        assertNull(PartnerSession.match("uid-a", "rest_1", null))
        assertNull(PartnerSession.match("", "rest_1", ""))
    }

    @Test fun malformedRestaurantIdIsIgnored() = assertNull(PartnerSession.match("uid-a", "a/b", "uid-a"))
}
