package vibro.navigator.nav.model;

public final class NavPauseStatus {
    public enum LocationAvailability { AVAILABLE, DISABLED, WAITING }

    public final boolean paused;
    public final LocationAvailability locationAvailability;

    public NavPauseStatus(boolean paused) {
        this(paused, LocationAvailability.AVAILABLE);
    }

    public NavPauseStatus(boolean paused, LocationAvailability locationAvailability) {
        this.paused = paused;
        this.locationAvailability = locationAvailability;
    }
}
