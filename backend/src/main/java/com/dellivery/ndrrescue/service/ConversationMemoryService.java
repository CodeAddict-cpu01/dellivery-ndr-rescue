package com.dellivery.ndrrescue.service;
import com.dellivery.ndrrescue.agent.ConversationContext;
import com.dellivery.ndrrescue.entity.Conversation;
import com.dellivery.ndrrescue.enums.CustomerIntent;
import com.dellivery.ndrrescue.safety.EncryptionService;
import org.springframework.stereotype.Service;
import java.util.Properties;
import java.io.StringReader;
import java.io.StringWriter;
@Service
public class ConversationMemoryService {
    private final EncryptionService encryption;
    public ConversationMemoryService(
            EncryptionService encryption
    ) {
        this.encryption = encryption;
    }
    public ConversationContext load(
            Conversation conversation
    ) {
        ConversationContext context =
                new ConversationContext();
        if (conversation.getEncryptedContext() == null) {
            return context;
        }
        try {
            String decrypted = encryption.decrypt(
                    conversation.getEncryptedContext());
            Properties values = new Properties();
            values.load(new StringReader(decrypted));
            String intent = values.getProperty("intent");
            if (intent != null) {
                context.setPendingIntent(
                        CustomerIntent.valueOf(intent));
            }
            context.setDeliveryDate(
                    values.getProperty("date"));
            context.setDeliverySlot(
                    values.getProperty("slot"));
            context.setAddressLine1(
                    values.getProperty("address"));
            context.setLandmark(
                    values.getProperty("landmark"));
            context.setCity(
                    values.getProperty("city"));
            context.setPincode(
                    values.getProperty("pincode"));
            context.setAwaitingConfirmation(
                    Boolean.parseBoolean(
                        values.getProperty("confirmation")));
            return context;
        } catch (Exception ex) {
            throw new IllegalStateException(
                    "Unable to load conversation context");
        }
    }
    public void save(
            Conversation conversation,
            ConversationContext context
    ) {
        try {
            Properties values = new Properties();
            if (context.getPendingIntent() != null) {
                values.setProperty(
                        "intent",
                        context.getPendingIntent().name());
            }
            put(values, "date",
                    context.getDeliveryDate());
            put(values, "slot",
                    context.getDeliverySlot());
            put(values, "address",
                    context.getAddressLine1());
            put(values, "landmark",
                    context.getLandmark());
            put(values, "city",
                    context.getCity());
            put(values, "pincode",
                    context.getPincode());
            values.setProperty(
                    "confirmation",
                    Boolean.toString(
                        context.isAwaitingConfirmation()));
            StringWriter writer = new StringWriter();
            values.store(writer, null);
            conversation.setEncryptedContext(
                    encryption.encrypt(writer.toString()));
        } catch (Exception ex) {
            throw new IllegalStateException(
                    "Unable to save conversation context");
        }
    }
    // Used for private customer-facing transcript fields, never ordinary ops text.
    public String encryptPrivateReply(String value) {
        return encryption.encrypt(value);
    }

    public void clear(Conversation conversation) {
        conversation.setEncryptedContext(null);
    }
    private void put(
            Properties values,
            String key,
            String value
    ) {
        if (value != null) {
            values.setProperty(key, value);
        }
    }
}