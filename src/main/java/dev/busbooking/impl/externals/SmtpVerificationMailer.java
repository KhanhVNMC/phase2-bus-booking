package dev.busbooking.impl.externals;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.Properties;

import dev.busbooking.domain.externals.IVerificationMailer;
import dev.busbooking.domain.settings.IMailSettings;
import jakarta.mail.Authenticator;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.PasswordAuthentication;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;

public class SmtpVerificationMailer implements IVerificationMailer {
	private static final String SUBJECT = "Xác minh email - Bus Booking";

	private final Session session;
	private final InternetAddress fromAddress;

	public SmtpVerificationMailer(IMailSettings settings) {
		if (settings == null) {
			throw new IllegalArgumentException("Mail settings are required");
		}
		String host = settings.getSmtpHost();
		String from = settings.getSmtpFrom();
		int port = settings.getSmtpPort();
		int timeoutMs = settings.getSmtpTimeoutMs();
		if (host == null || host.isBlank()) {
			throw new IllegalArgumentException("SMTP_HOST is required");
		}
		if (from == null || from.isBlank()) {
			throw new IllegalArgumentException("SMTP_FROM is required");
		}
		if (port < 1 || port > 65_535) {
			throw new IllegalArgumentException("SMTP_PORT must be between 1 and 65535");
		}
		if (timeoutMs <= 0) {
			throw new IllegalArgumentException("SMTP_TIMEOUT_MS must be positive");
		}
		try {
			this.fromAddress = new InternetAddress(from.trim(), true);
		} catch (AddressException e) {
			throw new IllegalArgumentException("SMTP_FROM is not a valid email address", e);
		}

		Properties props = new Properties();
		props.put("mail.transport.protocol", "smtp");
		props.put("mail.smtp.host", host.trim());
		props.put("mail.smtp.port", String.valueOf(port));
		props.put("mail.smtp.auth", String.valueOf(settings.isSmtpAuth()));
		props.put("mail.smtp.starttls.enable", String.valueOf(settings.isSmtpStarttls()));
		props.put("mail.smtp.starttls.required", String.valueOf(settings.isSmtpStarttls()));
		String timeout = String.valueOf(timeoutMs);
		props.put("mail.smtp.connectiontimeout", timeout);
		props.put("mail.smtp.timeout", timeout);
		props.put("mail.smtp.writetimeout", timeout);

		if (settings.isSmtpAuth()) {
			String username = settings.getSmtpUsername();
			String password = settings.getSmtpPassword();
			if (username == null || username.isBlank() || password == null || password.isBlank()) {
				throw new IllegalArgumentException("SMTP_USERNAME and SMTP_PASSWORD are required when SMTP_AUTH is true");
			}
			String authUser = username.trim();
			this.session = Session.getInstance(props, new Authenticator() {
				@Override
				protected PasswordAuthentication getPasswordAuthentication() {
					return new PasswordAuthentication(authUser, password);
				}
			});
		} else {
			this.session = Session.getInstance(props);
		}
	}

	@Override
	public void sendVerificationCode(String email, String code, int validMinutes) {
		try {
			MimeMessage message = new MimeMessage(this.session);
			message.setFrom(this.fromAddress);
			message.setRecipient(Message.RecipientType.TO, new InternetAddress(email, true));
			message.setSentDate(new Date());
			message.setSubject(SUBJECT, StandardCharsets.UTF_8.name());
			String body = "Mã xác minh email của bạn: " + code
				+ "\nMã có hiệu lực trong " + validMinutes + " phút."
				+ "\nKhông chia sẻ mã này với người khác."
				+ "\nNếu bạn không đăng ký, hãy bỏ qua email này.";
			message.setText(body, StandardCharsets.UTF_8.name(), "plain");
			Transport.send(message);
		} catch (MessagingException e) {
			// keep SMTP credentials and OTP out of the error message
			throw new RuntimeException("SMTP delivery failed (" + e.getClass().getSimpleName() + ")");
		}
	}
}
