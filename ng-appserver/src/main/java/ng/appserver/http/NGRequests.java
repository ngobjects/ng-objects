package ng.appserver.http;

import java.io.InputStream;
import java.util.List;
import java.util.Map;

import ng.appserver.NGApplication;
import ng.appserver.properties.NGProperties;

/**
 * Creates requests from what the adaptor received
 */

public class NGRequests {

	/**
	 * The limits read from the properties of the application they were read for, kept since properties don't change while an application runs
	 */
	private record CachedLimits( NGProperties properties, NGRequestLimits limits ) {}

	private static volatile CachedLimits _cachedLimits;

	private NGRequests() {}

	/**
	 * @return The request limits set by the running application's properties, DEFAULT if no application is running
	 */
	private static NGRequestLimits limits() {
		final NGApplication application = NGApplication.application();

		if( application == null ) {
			return NGRequestLimits.DEFAULT;
		}

		final CachedLimits cached = _cachedLimits;

		if( cached != null && cached.properties() == application.properties() ) {
			return cached.limits();
		}

		final NGRequestLimits limits = NGRequestLimits.from( application.properties() );
		_cachedLimits = new CachedLimits( application.properties(), limits );
		return limits;
	}

	/**
	 * @param queryString The URI's query string, still percent-encoded. null if the URI has none.
	 * @param body The request's body. Readable only while the adaptor is handling the request.
	 * @param multipartParser Splits a multipart body into its parts. null if the adaptor doesn't provide one, in which case a multipart body is left as it is.
	 * @return A request for what the adaptor received, with a multipart body if its content type is multipart/form-data. Invoke _close() on it once its response has been sent.
	 */
	public static NGRequest of( final String method, final String uri, final String queryString, final Map<String, List<String>> headers, final InputStream body, final String remoteAddress, final NGMultipartParser multipartParser ) {
		return new NGStandardRequest( method, uri, queryString, headers, body, remoteAddress, multipartParser, limits() );
	}
}
