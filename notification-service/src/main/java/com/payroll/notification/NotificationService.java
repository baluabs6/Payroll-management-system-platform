package com.payroll.notification;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.payroll.notification.NotificationServiceApplication.PayslipEvent;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final NotificationProperties props;
    private final ObjectProvider<JavaMailSender> mailSender;
    private final ObjectMapper mapper;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    public NotificationService(NotificationProperties props, ObjectProvider<JavaMailSender> mailSender, ObjectMapper mapper) {
        this.props = props;
        this.mailSender = mailSender;
        this.mapper = mapper;
    }

    public void handle(PayslipEvent e) {
        sendEmail(e);
        callWebhooks(e);
    }

    void sendEmail(PayslipEvent e) {
        String subject = subject(e);
        String body = body(e);
        JavaMailSender sender = mailSender.getIfAvailable();
        if (!props.getMail().isEnabled() || sender == null || e.email() == null || e.email().isBlank()) {
            log.info("[mail not sent: disabled or no address] {} -> {}: {}", e.employeeCode(), e.email(), subject);
            return;
        }
        SimpleMailMessage m = new SimpleMailMessage();
        m.setFrom(props.getMail().getFrom());
        m.setTo(e.email());
        m.setSubject(subject);
        m.setText(body);
        sender.send(m);
        log.info("mail sent to {} for {} {}", e.employeeCode(), e.payPeriod(), e.eventType());
    }

    static String subject(PayslipEvent e) {
        String type = e.eventType() == null ? "payslip.approved" : e.eventType();
        return switch (type) {
            case "payslip.revised" -> "Your payslip for " + e.payPeriod() + " was revised";
            case "payslip.reversed" -> "Your payslip for " + e.payPeriod() + " was cancelled";
            default -> "Your payslip for " + e.payPeriod() + " is ready";
        };
    }

    String body(PayslipEvent e) {
        String type = e.eventType() == null ? "payslip.approved" : e.eventType();
        String name = e.employeeName() == null ? "" : e.employeeName();
        StringBuilder sb = new StringBuilder("Hello ").append(name).append(",\n\n");
        switch (type) {
            case "payslip.revised" -> sb.append("Your payslip for ").append(e.payPeriod()).append(" was revised (revision ")
                    .append(e.revision()).append("). Net pay changed from ").append(e.previousNetPay()).append(" to ")
                    .append(e.netPay()).append(".\n");
            case "payslip.reversed" -> sb.append("Your payslip for ").append(e.payPeriod())
                    .append(" was cancelled. Please contact HR or Payroll if you have questions.\n");
            default -> sb.append("Your payslip for ").append(e.payPeriod()).append(" is ready. Net pay: ")
                    .append(e.netPay()).append(".\n");
        }
        return sb.append("\nView and download it in the payroll portal: ").append(props.getPortalUrl()).append("\n").toString();
    }

    void callWebhooks(PayslipEvent e) {
        if (props.getWebhooks().isEmpty()) {
            return;
        }
        String json;
        try {
            json = mapper.writeValueAsString(e);
        } catch (JsonProcessingException ex) {
            log.warn("cannot serialise event for webhooks: {}", ex.getMessage());
            return;
        }
        for (NotificationProperties.Webhook w : props.getWebhooks()) {
            if (w.getUrl() == null || w.getUrl().isBlank()) {
                continue;
            }
            try {
                HttpRequest req = HttpRequest.newBuilder(URI.create(w.getUrl()))
                        .timeout(Duration.ofSeconds(10))
                        .header("Content-Type", "application/json")
                        .header("X-Signature", "sha256=" + sign(w.getSecret(), json))
                        .header("X-Event-Type", e.eventType() == null ? "payslip.approved" : e.eventType())
                        .POST(HttpRequest.BodyPublishers.ofString(json)).build();
                HttpResponse<Void> res = http.send(req, HttpResponse.BodyHandlers.discarding());
                if (res.statusCode() >= 300) {
                    log.warn("webhook {} answered {}", w.getUrl(), res.statusCode());
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception ex) {
                log.warn("webhook {} failed: {}", w.getUrl(), ex.getMessage());
            }
        }
    }

    static String sign(String secret, String payload) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec((secret == null ? "" : secret).getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
    }
}
