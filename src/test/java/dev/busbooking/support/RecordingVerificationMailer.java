package dev.busbooking.support;

import java.util.ArrayList;
import java.util.List;

import dev.busbooking.domain.externals.IVerificationMailer;

public class RecordingVerificationMailer implements IVerificationMailer {
	public record SentMail(String email, String code, int validMinutes) {}

	private final List<SentMail> sent = new ArrayList<>();
	private RuntimeException failure;

	public void failWith(RuntimeException failure) {
		this.failure = failure;
	}

	public List<SentMail> sent() {
		return List.copyOf(sent);
	}

	public int count() {
		return sent.size();
	}

	public SentMail last() {
		return sent.getLast();
	}

	@Override
	public void sendVerificationCode(String email, String code, int validMinutes) {
		if (failure != null) {
			throw failure;
		}
		sent.add(new SentMail(email, code, validMinutes));
	}
}
