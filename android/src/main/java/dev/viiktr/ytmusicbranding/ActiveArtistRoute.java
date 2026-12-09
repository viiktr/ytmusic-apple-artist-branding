package dev.viiktr.ytmusicbranding;

/**
 * JVM-testable specification of the route guard used by the Morphe extension.
 * A route update always clears the previous value before attempting to parse
 * and publish the next browse ID.
 */
public final class ActiveArtistRoute {
    private String browseId;

    public synchronized void beginRouteUpdate() {
        browseId = null;
    }

    public synchronized void publishBrowseId(String value) {
        browseId = value;
    }

    public synchronized String currentBrowseId() {
        return browseId;
    }

    public synchronized boolean isArtistChannelRoute() {
        return browseId != null && browseId.startsWith("UC") && browseId.length() > 2;
    }
}
