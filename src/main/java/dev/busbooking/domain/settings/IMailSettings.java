package dev.busbooking.domain.settings;

// what the verification mailer needs from the config, the composition root implements it
public interface IMailSettings {
	boolean isSmtpEnabled();
	String getSmtpHost();
	int getSmtpPort();
	String getSmtpFrom();
	String getSmtpUsername();
	String getSmtpPassword();
	boolean isSmtpAuth();
	boolean isSmtpStarttls();
	int getSmtpTimeoutMs();
	int getMailMaxRetries();
	int getMailQueueCapacity();
}
