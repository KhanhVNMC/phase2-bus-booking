package dev.busbooking.impl.externals;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import dev.busbooking.domain.settings.IMailSettings;

class SmtpVerificationMailerTest {

	@Test
	void constructsWithValidSettingsWithAndWithoutAuth() {
		assertDoesNotThrow(() -> new SmtpVerificationMailer(validSettings()));
		assertDoesNotThrow(() -> new SmtpVerificationMailer(
			validSettings().withAuth(true, "smtp-user", "smtp-pass")
		));
	}

	@Test
	void rejectsNullSettings() {
		assertThrows(IllegalArgumentException.class, () -> new SmtpVerificationMailer(null));
	}

	@ParameterizedTest
	@MethodSource("invalidSettings")
	void rejectsInvalidConstructorSettings(IMailSettings settings) {
		assertThrows(IllegalArgumentException.class, () -> new SmtpVerificationMailer(settings));
	}

	@Test
	void rejectsMalformedRecipientBeforeNetworkAndRedactsSecrets() {
		SmtpVerificationMailer mailer = new SmtpVerificationMailer(
			validSettings().withAuth(true, "mailer-user", "super-secret-smtp-pass")
		);

		RuntimeException ex = assertThrows(
			RuntimeException.class,
			() -> mailer.sendVerificationCode("bad recipient@example.com", "987654", 10)
		);

		assertTrue(ex.getMessage().contains("AddressException"));
		assertFalse(ex.getMessage().contains("987654"));
		assertFalse(ex.getMessage().contains("super-secret-smtp-pass"));
	}

	private static Stream<IMailSettings> invalidSettings() {
		return Stream.of(
			validSettings().withHost(null),
			validSettings().withHost("   "),
			validSettings().withFrom(null),
			validSettings().withFrom("   "),
			validSettings().withFrom("not-an-email"),
			validSettings().withFrom("bad@@example.com"),
			validSettings().withPort(0),
			validSettings().withPort(-1),
			validSettings().withPort(65_536),
			validSettings().withTimeoutMs(0),
			validSettings().withTimeoutMs(-500),
			validSettings().withAuth(true, null, "secret"),
			validSettings().withAuth(true, "   ", "secret"),
			validSettings().withAuth(true, "user", null),
			validSettings().withAuth(true, "user", "   ")
		);
	}

	private static StubMailSettings validSettings() {
		return new StubMailSettings(
			true, "localhost", 1025, "no-reply@busbooking.local",
			"", "", false, false, 5_000, 3, 16
		);
	}

	private record StubMailSettings(
		boolean smtpEnabled,
		String smtpHost,
		int smtpPort,
		String smtpFrom,
		String smtpUsername,
		String smtpPassword,
		boolean smtpAuth,
		boolean smtpStarttls,
		int smtpTimeoutMs,
		int mailMaxRetries,
		int mailQueueCapacity
	) implements IMailSettings {

		StubMailSettings withHost(String host) {
			return new StubMailSettings(smtpEnabled, host, smtpPort, smtpFrom, smtpUsername, smtpPassword, smtpAuth, smtpStarttls, smtpTimeoutMs, mailMaxRetries, mailQueueCapacity);
		}

		StubMailSettings withPort(int port) {
			return new StubMailSettings(smtpEnabled, smtpHost, port, smtpFrom, smtpUsername, smtpPassword, smtpAuth, smtpStarttls, smtpTimeoutMs, mailMaxRetries, mailQueueCapacity);
		}

		StubMailSettings withFrom(String from) {
			return new StubMailSettings(smtpEnabled, smtpHost, smtpPort, from, smtpUsername, smtpPassword, smtpAuth, smtpStarttls, smtpTimeoutMs, mailMaxRetries, mailQueueCapacity);
		}

		StubMailSettings withTimeoutMs(int timeoutMs) {
			return new StubMailSettings(smtpEnabled, smtpHost, smtpPort, smtpFrom, smtpUsername, smtpPassword, smtpAuth, smtpStarttls, timeoutMs, mailMaxRetries, mailQueueCapacity);
		}

		StubMailSettings withAuth(boolean auth, String username, String password) {
			return new StubMailSettings(smtpEnabled, smtpHost, smtpPort, smtpFrom, username, password, auth, smtpStarttls, smtpTimeoutMs, mailMaxRetries, mailQueueCapacity);
		}

		@Override public boolean isSmtpEnabled() { return smtpEnabled; }
		@Override public String getSmtpHost() { return smtpHost; }
		@Override public int getSmtpPort() { return smtpPort; }
		@Override public String getSmtpFrom() { return smtpFrom; }
		@Override public String getSmtpUsername() { return smtpUsername; }
		@Override public String getSmtpPassword() { return smtpPassword; }
		@Override public boolean isSmtpAuth() { return smtpAuth; }
		@Override public boolean isSmtpStarttls() { return smtpStarttls; }
		@Override public int getSmtpTimeoutMs() { return smtpTimeoutMs; }
		@Override public int getMailMaxRetries() { return mailMaxRetries; }
		@Override public int getMailQueueCapacity() { return mailQueueCapacity; }
	}
}
