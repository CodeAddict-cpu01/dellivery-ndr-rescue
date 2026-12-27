package com.dellivery.ndrrescue.agent;

import java.time.LocalDate;
import java.time.ZoneId;

/** Single production source of delivery-date policy. Tests can freeze this seam. */
public final class DeliveryCalendar {
    private DeliveryCalendar() {}
    public static LocalDate today() {
        return LocalDate.now(ZoneId.of("Asia/Kolkata"));
    }
}