package dev.masterlxz.oficina.checkpoint.remote;

/** Client-side result of the CAPABILITY handshake with the server. */
public final class RemoteCapability {
	public enum Access {
		UNKNOWN,
		ALLOWED,
		DENIED,
		LEGACY
	}

	private Access access = Access.UNKNOWN;
	private int features;

	public void reset() {
		access = Access.UNKNOWN;
		features = 0;
	}

	public void allow(int features) {
		this.access = Access.ALLOWED;
		this.features = features < 0 ? 0 : features;
	}

	public void deny(int features) {
		this.access = Access.DENIED;
		this.features = features < 0 ? 0 : features;
	}

	public void legacy() {
		access = Access.LEGACY;
		features = 0;
	}

	public void apply(RemoteProtocol.Response response, String error) {
		if (error != null || response == null) {
			legacy();
		} else if (!response.ok()) {
			deny(0);
		} else if (response.allowed()) {
			allow(response.features());
		} else {
			deny(response.features());
		}
	}

	public Access access() {
		return access;
	}

	public boolean visible() {
		return access == Access.ALLOWED || access == Access.LEGACY || access == Access.DENIED;
	}

	public boolean hasFeature(int feature) {
		return access == Access.ALLOWED && feature != 0 && (features & feature) == feature;
	}
}
