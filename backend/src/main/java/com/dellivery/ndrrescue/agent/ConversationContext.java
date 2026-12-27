package com.dellivery.ndrrescue.agent;
import com.dellivery.ndrrescue.enums.CustomerIntent;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;
@Getter
@Setter
@NoArgsConstructor
public class ConversationContext {
    private CustomerIntent pendingIntent;
    private String deliveryDate;
    private String deliverySlot;
    private String addressLine1;
    private String landmark;
    private String city;
    private String pincode;
    private boolean awaitingConfirmation;
    public boolean hasDeliveryDetails() {
        return deliveryDate != null
                && deliverySlot != null;
    }
    public boolean hasAddressDetails() {
        return addressLine1 != null
                && !addressLine1.isBlank()
                && landmark != null
                && !landmark.isBlank()
                && city != null
                && !city.isBlank()
                && pincode != null
                && pincode.matches("[1-9][0-9]{5}");
    }
}