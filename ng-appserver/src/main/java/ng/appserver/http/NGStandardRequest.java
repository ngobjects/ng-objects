package ng.appserver.http;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;

import ng.appserver.NGContext;

/**
 * A request as an adaptor received it: its head, and its body, of the kind its content type calls for
 */

class NGStandardRequest implements NGRequest {

	/**
	 * The request's line, headers and origin, and what's parsed from them: everything about the request apart from its body
	 */
	private final NGRequestHead _head;

	/**
	 * The request's body as it arrived
	 */
	private final NGRequestContent _content;

	/**
	 * What the request's body is, reading it from _content
	 */
	private final NGRequestBody _body;

	private final NGRequestLimits _limits;

	/**
	 * The request's form values, from the query string and the body. null until something asks for them.
	 */
	private Map<String, List<String>> _formValues;

	/**
	 * @param queryString The URI's query string, still percent-encoded. null if the URI has none.
	 * @param body The request's body. Readable only while the adaptor is handling the request.
	 * @param multipartParser Splits a multipart body into its parts. null if the adaptor doesn't provide one, in which case a multipart body is a standard one.
	 */
	NGStandardRequest( final String method, final String uri, final String queryString, final Map<String, List<String>> headers, final InputStream body, final String remoteAddress, final NGMultipartParser multipartParser, final NGRequestLimits limits ) {
		Objects.requireNonNull( limits );
		_head = new NGRequestHead( method, uri, queryString, headers, remoteAddress );
		_content = new NGRequestContent( body );
		_body = body( _head.contentType(), _content, multipartParser, limits );
		_limits = limits;
	}

	/**
	 * @return The body the given content type calls for: multipart if it's multipart/form-data with a boundary, and there's a parser to split it
	 */
	private static NGRequestBody body( final String contentType, final NGRequestContent content, final NGMultipartParser multipartParser, final NGRequestLimits limits ) {
		if( multipartParser != null && contentType != null && "multipart/form-data".equalsIgnoreCase( NGRequestHead.mediaType( contentType ) ) ) {
			final String boundary = NGRequestHead.parameter( contentType, "boundary" );

			if( boundary != null && !boundary.isEmpty() ) {
				return new NGRequestBody.Multipart( content, boundary, multipartParser, limits );
			}
		}

		return new NGRequestBody.Standard( content, contentType, limits );
	}

	@Override
	public NGRequestBody body() {
		return _body;
	}

	@Override
	public String method() {
		return _head.method();
	}

	@Override
	public String uri() {
		return _head.uri();
	}

	@Override
	public Map<String, List<String>> headers() {
		return _head.headers();
	}

	@Override
	public void setHeaders( final Map<String, List<String>> headers ) {
		_head.setHeaders( headers );
	}

	@Override
	public String remoteAddress() {
		return _head.remoteAddress();
	}

	@Override
	public Map<String, List<String>> cookieValues() {
		return _head.cookieValues();
	}

	@Override
	public NGContext context() {
		return _head.context( this );
	}

	@Override
	public void _setContext( final NGContext context ) {
		_head.setContext( context );
	}

	/**
	 * @return The request's form values: the query string's, followed by the body's (a form-encoded body's fields, or a multipart body's fields that aren't files). Only the query string's if the body was read as a stream. Parsed on first invocation.
	 * @throws IllegalArgumentException If the query string has more fields, or the body more fields, parts or bytes, than the request's limits allow
	 */
	@Override
	public synchronized Map<String, List<String>> formValues() {
		if( _formValues == null ) {
			final Map<String, List<String>> formValues = _head.parseQueryValues( _limits.maxFormFields() );

			final Map<String, List<String>> bodyValues = switch( _body ) {
				case NGRequestBody.Standard standard -> standard.formValues();
				case NGRequestBody.Multipart multipart -> multipart.formValues();
			};

			for( final Entry<String, List<String>> entry : bodyValues.entrySet() ) {
				formValues.computeIfAbsent( entry.getKey(), _unused -> new ArrayList<>() ).addAll( entry.getValue() );
			}

			_formValues = formValues;
		}

		return _formValues;
	}

	@Override
	public byte[] contentBytes() {
		return _content.bytes( null ).clone();
	}

	@Override
	public InputStream contentStream() {
		return _content.stream( "contentStream()" );
	}

	/**
	 * Deletes the temporary files holding a multipart body's collected parts
	 */
	@Override
	public void _close() {
		if( _body instanceof NGRequestBody.Multipart multipart ) {
			multipart.close();
		}
	}

	@Override
	public String toString() {
		return "NGStandardRequest [" + _head.describe() + "]";
	}
}
