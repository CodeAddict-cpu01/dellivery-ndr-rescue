package com.dellivery.ndrrescue.agent;
import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import static org.junit.jupiter.api.Assertions.*;
class DeliveryDetailsServiceTest {
    private final DeliveryDetailsService service =
            new DeliveryDetailsService();
    private final LocalDate today =
            LocalDate.of(2026, 12, 26);
    @Test
    void testToday() {
        assertEquals(today,
                service.extractDate("Today evening", today));
    }
    @Test
    void testTomorrow() {
        assertEquals(today.plusDays(1),
                service.extractDate("Tomorrow morning", today));
    }
    @Test
    void testExplicitDate() {
        assertEquals(LocalDate.of(2026, 12, 28),
                service.extractDate("2026-12-28 morning", today));
    }
    @Test
    void testWeekday() {
        assertEquals(LocalDate.of(2026, 12, 28),
                service.extractDate("Monday morning", today));
    }
    @Test
    void testEnglishSlots() {
        assertEquals("morning",
                service.extractSlot("Monday morning"));
        assertEquals("afternoon",
                service.extractSlot("Today afternoon"));
        assertEquals("evening",
                service.extractSlot("Tomorrow evening"));
    }
    @Test
    void testMultilingualSlots() {
        assertEquals("morning",
                service.extractSlot("सुबह"));
        assertEquals("evening",
                service.extractSlot("shaam"));
        assertEquals("afternoon",
                service.extractSlot("மதியம்"));
    }
    @Test
    void testSundayRejected() {
        assertFalse(service.isValidDate(
                today.plusDays(1), today));
    }
    @Test
    void testPastDateRejected() {
        assertFalse(service.isValidDate(
                today.minusDays(1), today));
    }
    @Test
    void testOutsideWindowRejected() {
        assertFalse(service.isValidDate(
                today.plusDays(4), today));
    }
    @Test
    void testValidDate() {
        assertTrue(service.isValidDate(
                today.plusDays(2), today));
    }
    @Test
    void testAmbiguousSlot() {
        assertNull(service.extractSlot(
                "morning or evening"));
    }
    @Test
    void testInvalidDate() {
        assertNull(service.extractDate(
                "2026-02-30", today));
    }
}