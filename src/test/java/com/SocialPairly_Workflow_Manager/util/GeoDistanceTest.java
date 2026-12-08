package com.SocialPairly_Workflow_Manager.util;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Constructor;

import static org.junit.jupiter.api.Assertions.*;

class GeoDistanceTest {

    @Test
    void milesBetweenSamePointIsZero() {
        assertEquals(0.0, GeoDistance.milesBetween(30.2672, -97.7431, 30.2672, -97.7431), 0.001);
    }

    @Test
    void milesBetweenKnownCitiesIsReasonable() {
        // Austin, TX -> Dallas, TX is roughly 180–200 miles
        double miles = GeoDistance.milesBetween(30.2672, -97.7431, 32.7767, -96.7970);
        assertTrue(miles > 150 && miles < 250, "expected Austin–Dallas ~180 miles, got " + miles);
    }

    @Test
    void withinMilesReturnsFalseWhenAnyCoordinateIsNull() {
        assertFalse(GeoDistance.withinMiles(null, -97.0, 30.0, -96.0, 50));
        assertFalse(GeoDistance.withinMiles(30.0, null, 30.0, -96.0, 50));
        assertFalse(GeoDistance.withinMiles(30.0, -97.0, null, -96.0, 50));
        assertFalse(GeoDistance.withinMiles(30.0, -97.0, 30.0, null, 50));
    }

    @Test
    void withinMilesRespectsRadius() {
        assertTrue(GeoDistance.withinMiles(30.2672, -97.7431, 30.2672, -97.7431, 1));
        assertFalse(GeoDistance.withinMiles(30.2672, -97.7431, 32.7767, -96.7970, 50));
        assertTrue(GeoDistance.withinMiles(30.2672, -97.7431, 32.7767, -96.7970, 250));
    }

    @Test
    void utilityConstructorIsPrivate() throws Exception {
        Constructor<GeoDistance> ctor = GeoDistance.class.getDeclaredConstructor();
        assertFalse(ctor.canAccess(null));
        ctor.setAccessible(true);
        assertNotNull(ctor.newInstance());
    }
}
