package dev.busbooking.domain.settings;

// what the api edge needs from the config, the composition root implements it
public interface IApiSettings {
	boolean isApiV1Enabled();
	boolean isInstantPayPathEnabled();
}
