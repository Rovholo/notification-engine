package com.bitkulcha.notification_engine.service;

import com.bitkulcha.notification_engine.domain.model.EmailAttachmentImmtbl;
import com.bitkulcha.notification_engine.domain.model.EmailMessageModelImmtbl;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

import java.nio.charset.StandardCharsets;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SmtpEmailServiceTest {

    @Test
    void sendEmail_sendsToEveryRecipientFromTheConfiguredAddress() {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        SmtpEmailService emailService = new SmtpEmailService(mailSender, "noreply@example.com");

        emailService.sendEmail(EmailMessageModelImmtbl.builder()
                .addTo("a@b.com", "c@d.com")
                .subject("Door")
                .body("Your door opened")
                .build());

        ArgumentCaptor<SimpleMailMessage> captor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(captor.capture());
        SimpleMailMessage sent = captor.getValue();
        assertThat(sent.getFrom()).isEqualTo("noreply@example.com");
        assertThat(sent.getTo()).containsExactly("a@b.com", "c@d.com");
        assertThat(sent.getSubject()).isEqualTo("Door");
        assertThat(sent.getText()).isEqualTo("Your door opened");
    }

    @Test
    void sendEmail_withAttachments_sendsAMultipartMessageWithEachFile() throws Exception {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        when(mailSender.createMimeMessage()).thenReturn(new MimeMessage(Session.getInstance(new Properties())));
        SmtpEmailService emailService = new SmtpEmailService(mailSender, "noreply@example.com");

        emailService.sendEmail(EmailMessageModelImmtbl.builder()
                .addTo("a@b.com")
                .subject("Invoice")
                .body("Your invoice is attached")
                .addAttachments(EmailAttachmentImmtbl.builder().fileName("INV-000001.pdf")
                        .contentType("application/pdf").content("%PDF-1.4".getBytes(StandardCharsets.US_ASCII)).build())
                .build());

        ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender).send(captor.capture());
        MimeMessage sent = captor.getValue();
        sent.saveChanges();
        assertThat(sent.getSubject()).isEqualTo("Invoice");
        assertThat(sent.getAllRecipients()).extracting(Object::toString).containsExactly("a@b.com");
        MimeMultipart parts = (MimeMultipart) sent.getContent();
        assertThat(parts.getCount()).isEqualTo(2);
        assertThat(parts.getBodyPart(1).getFileName()).isEqualTo("INV-000001.pdf");
    }
}
