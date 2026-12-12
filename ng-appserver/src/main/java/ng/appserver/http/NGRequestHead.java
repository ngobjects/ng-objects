package ng.appserver.http;

import java.nio.charset.Charset;
import java.nio.charset.IllegalCharsetNameException;
import java.nio.charset.StandardCharsets;
import java.nio.charset.UnsupportedCharsetException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

import ng.appserver.NGApplication;
import ng.appserver.NGContext;

/**
 * What a request is apart from its body: its request line, headers and origin, and what's parsed from them.
 * A request holds one, beside its body.
 */

final class NGRequestHead {

	private final String _method;

	/**
	 * The URI's path, without the query string. For a request an adaptor created through NGApplication.createRequest(), with the application's URL rewrite patterns applied.
	 */
	private final String _uri;

	/**
	 * The URI's query string, still percent-encoded. null if the URI has none.
	 */
	private final String _queryString;

	/**
	 * The request's headers. Names are case-insensitive.
	 */
	private final Map<String, List<String>> _headers = new TreeMap<>( String.CASE_INSENSITIVE_ORDER );

	/**
	 * The network address of the client, as reported by the adaptor. null if the adaptor didn't provide one.
	 */
	private final String _remoteAddress;

	private NGContext _context;

	NGRequestHead( final String method, final String uri, final String queryString, final Map<String, List<String>> headers, final String remoteAddress ) {
		Objects.requireNonNull( method );
		Objects.requireNonNull( uri );
		Objects.requireNonNull( headers );

		_method = method;
		_uri = uri;
		_queryString = queryString;

		setHeaders( headers );
		_remoteAddress = remoteAddress;
	}

	String method() {
		return _method;
	}

	String uri() {
		return _uri;
	}

	String queryString() {
		return _queryString;
	}

	/**
	 * @return The request's headers. Names are case-insensitive, and neither the map nor its value lists can be modified.
	 */
	Map<String, List<String>> headers() {
		return Collections.unmodifiableMap( _headers );
	}

	/**
	 * Replaces the request's headers with the given ones
	 */
	void setHeaders( final Map<String, List<String>> headers ) {
		_headers.clear();

		for( final Map.Entry<String, List<String>> header : headers.entrySet() ) {
			_headers.put( header.getKey(), List.copyOf( header.getValue() ) );
		}
	}

	String remoteAddress() {
		return _remoteAddress;
	}

	/**
	 * @return The request's content type, from its Content-Type header. null if it has none.
	 */
	String contentType() {
		final List<String> values = _headers.get( "content-type" );
		return values == null || values.isEmpty() ? null : values.get( 0 );
	}

	/**
	 * @return The query string's form values, freshly parsed. Empty if the URI has no query string.
	 * @throws IllegalArgumentException If the query string has more than maxFields fields
	 */
	Map<String, List<String>> parseQueryValues( final int maxFields ) {
		if( _queryString == null ) {
			return new LinkedHashMap<>();
		}

		return NGFormValues.parse( _queryString.getBytes( StandardCharsets.UTF_8 ), StandardCharsets.UTF_8, maxFields );
	}

	/**
	 * @return The values of the request's cookies, parsed from its Cookie headers. Parsed on each invocation, since the headers can change.
	 */
	Map<String, List<String>> cookieValues() {
		final List<String> cookieHeaders = _headers.get( "cookie" );
		return parseCookieValues( cookieHeaders == null ? List.of() : cookieHeaders );
	}

	/**
	 * Parses the values of a request's Cookie headers (RFC 6265: "name=value; name2=value2") into cookie values, leniently:
	 *
	 * - Each header is split on ';', and each pair on its first '='. Whitespace around names and values is ignored.
	 * - A value wrapped in double quotes loses the quotes. Values are otherwise kept as they are: cookie values are opaque, so nothing is decoded.
	 * - A pair without '=', or with an empty name, isn't a cookie and is skipped. The rest of the header is still read.
	 * - Names are case-sensitive. A name sent more than once keeps every value, in the order sent.
	 *
	 * HTTP/2 clients may send several Cookie headers, which together hold the request's cookies.
	 *
	 * @param headerValues The values of the request's Cookie headers
	 * @return The cookie values in the given headers, by name
	 */
	static Map<String, List<String>> parseCookieValues( final List<String> headerValues ) {
		Objects.requireNonNull( headerValues );

		final Map<String, List<String>> cookieValues = new LinkedHashMap<>();

		for( final String headerValue : headerValues ) {
			for( final String pair : headerValue.split( ";" ) ) {
				final int equals = pair.indexOf( '=' );

				if( equals == -1 ) {
					continue;
				}

				final String name = pair.substring( 0, equals ).strip();

				if( name.isEmpty() ) {
					continue;
				}

				String value = pair.substring( equals + 1 ).strip();

				if( value.length() >= 2 && value.startsWith( "\"" ) && value.endsWith( "\"" ) ) {
					value = value.substring( 1, value.length() - 1 );
				}

				cookieValues.computeIfAbsent( name, _unused -> new ArrayList<>() ).add( value );
			}
		}

		return cookieValues;
	}

	/**
	 * FIXME: This method needs to be thread safe // Hugi 2021-11-28
	 *
	 * @param request The request this is the head of
	 */
	NGContext context( final NGRequest request ) {
		if( _context == null ) {
			_context = NGApplication.application().createContextForRequest( request );
		}

		return _context;
	}

	void setContext( final NGContext context ) {
		_context = context;
	}

	/**
	 * @return A description of the request, for its toString()
	 */
	String describe() {
		return "_method=" + _method + ", _uri=" + _uri + ", _queryString=" + _queryString + ", _headers=" + _headers;
	}

	/**
	 * @return The given content type without its parameters
	 */
	static String mediaType( final String contentType ) {
		final int semicolon = contentType.indexOf( ';' );
		return (semicolon == -1 ? contentType : contentType.substring( 0, semicolon )).trim();
	}

	/**
	 * @return The value of the given content type's named parameter, without quotes. null if it doesn't have it.
	 */
	static String parameter( final String contentType, final String name ) {
		final String[] parts = contentType.split( ";" );

		for( int i = 1; i < parts.length; i++ ) {
			final int equals = parts[i].indexOf( '=' );

			if( equals != -1 && name.equalsIgnoreCase( parts[i].substring( 0, equals ).trim() ) ) {
				return parts[i].substring( equals + 1 ).trim().replace( "\"", "" );
			}
		}

		return null;
	}

	/**
	 * @return The charset named by the given content type's charset parameter, UTF-8 if it names none (or one we don't know)
	 */
	static Charset charset( final String contentType ) {
		final String name = parameter( contentType, "charset" );

		if( name != null ) {
			try {
				return Charset.forName( name );
			}
			catch( IllegalCharsetNameException | UnsupportedCharsetException e ) {
				return StandardCharsets.UTF_8;
			}
		}

		return StandardCharsets.UTF_8;
	}
}
