package com.erp.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.erp.backend.email.EmailOutbox;
import com.erp.backend.email.EmailSender;
import com.erp.backend.entities.OutboxEmail;
import com.erp.backend.repositories.OutboxEmailRepository;

/** Emails are queued, sent once, and retried after a failure. */
@SpringBootTest(properties = "app.email.send-interval=PT1H")
class EmailOutboxTest {

    @Autowired private EmailOutbox outbox;
    @Autowired private OutboxEmailRepository emails;
    @MockitoBean private EmailSender sender;

    @Test
    void sendsQueuedEmailOnceAndIgnoresARepeatedKey() throws Exception {
        String recipient = "outbox-" + UUID.randomUUID() + "@example.fi";
        outbox.queue(null, "test:" + recipient, recipient, "Aihe", "Viesti");
        outbox.queue(null, "test:" + recipient, recipient, "Aihe", "Viesti");
        outbox.sendDue();
        outbox.sendDue();

        verify(sender, times(1)).send(recipient, "Aihe", "Viesti");
        OutboxEmail sent = emails.findByRecipientOrderById(recipient).get(0);
        assertThat(emails.findByRecipientOrderById(recipient)).hasSize(1);
        assertThat(sent.getStatus()).isEqualTo(OutboxEmail.Status.SENT);
        assertThat(sent.getSentAt()).isNotNull();
    }

    @Test
    void aFailedSendIsRetriedLater() throws Exception {
        String recipient = "retry-" + UUID.randomUUID() + "@example.fi";
        doThrow(new IllegalStateException("SMTP alhaalla")).when(sender).send(eq(recipient), anyString(), anyString());
        outbox.queue(null, null, recipient, "Aihe", "Viesti");
        outbox.sendDue();

        OutboxEmail waiting = emails.findByRecipientOrderById(recipient).get(0);
        assertThat(waiting.getStatus()).isEqualTo(OutboxEmail.Status.PENDING);
        assertThat(waiting.getAttempts()).isEqualTo(1);
        assertThat(waiting.getLastError()).contains("SMTP alhaalla");
        assertThat(waiting.getNextAttemptAt()).isAfter(waiting.getCreatedAt());

        // Not due yet: nothing is sent until the delay has passed.
        doNothing().when(sender).send(eq(recipient), anyString(), anyString());
        outbox.sendDue();
        verify(sender, times(1)).send(eq(recipient), anyString(), anyString());
    }
}
