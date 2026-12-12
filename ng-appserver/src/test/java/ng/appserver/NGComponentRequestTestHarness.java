package ng.appserver;

import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;

import ng.appserver.http.NGRequest;
import ng.appserver.http.NGRequestBody;
import ng.appserver.http.NGRequests;
import ng.appserver.http.NGResponse;
import ng.appserver.templating.NGComponent;

/**
 * Test harness for driving NGComponentRequestHandler end to end — request in, response out — without booting
 * an application, an adaptor or the session store.
 *
 * The pieces:
 *
 * - TestPage: a template-less page whose three phases are observable and scriptable (set actionHandler/renderCallback, read the invoked-flags)
 * - TestRequest: a plain request for a given URI and form values
 * - TestContext: an NGContext wired directly to a given NGSession, bypassing cookie/session store resolution
 * - handle(): constructs the request + context pair and pushes it through a fresh NGComponentRequestHandler
 *
 * Typical use: create an NGSession, save a TestPage in it's page cache under a contextID, then
 * handle( session, "/no/&lt;contextID&gt;.0", Map.of() ) and assert on the response, the page's flags and the cache's state.
 */
public class NGComponentRequestTestHarness {

	/**
	 * A page whose phase methods are scriptable and observable, and whose rendering requires no template:
	 * appendOrTraverse() appends the page's marker string, so a response's content identifies which page rendered it.
	 */
	public static class TestPage extends NGComponent {

		/**
		 * Invoked by invokeAction(). Defaults to returning null ("stay on the same page"). Set to script the action's result — or make it throw.
		 */
		public Function<NGContext, NGActionResults> actionHandler = context -> null;

		/**
		 * Invoked at the start of rendering. Defaults to a no-op. Set to observe/block/fail the render phase.
		 */
		public Runnable renderCallback = () -> {};

		public boolean takeValuesInvoked;
		public boolean actionInvoked;

		private final String _marker;

		public TestPage( final NGContext context, final String marker ) {
			super( context );
			_marker = marker;
		}

		@Override
		public void takeValuesFromRequest( NGRequest request, NGContext context ) {
			takeValuesInvoked = true;
		}

		@Override
		public NGActionResults invokeAction( NGRequest request, NGContext context ) {
			actionInvoked = true;
			return actionHandler.apply( context );
		}

		@Override
		public void appendOrTraverse( NGResponse response, NGContext context ) {
			renderCallback.run();
			response.appendContentString( _marker );
		}
	}

	/**
	 * A plain component action request with the given URI and form values, and no headers, cookies or body
	 */
	public static class TestRequest implements NGRequest {

		private final String _uri;
		private final Map<String, List<String>> _formValues;
		private final Map<String, List<String>> _headers = new TreeMap<>( String.CASE_INSENSITIVE_ORDER );
		private NGContext _context;

		public TestRequest( final String uri, final Map<String, List<String>> formValues ) {
			_uri = uri;
			_formValues = formValues;
		}

		@Override
		public String method() {
			return "GET";
		}

		@Override
		public String uri() {
			return _uri;
		}

		@Override
		public Map<String, List<String>> headers() {
			return _headers;
		}

		@Override
		public void setHeaders( final Map<String, List<String>> headers ) {
			_headers.clear();
			_headers.putAll( headers );
		}

		@Override
		public Map<String, List<String>> formValues() {
			return _formValues;
		}

		@Override
		public Map<String, List<String>> cookieValues() {
			return Map.of();
		}

		@Override
		public NGRequestBody body() {
			return NGRequests.of( "GET", _uri, null, Map.of(), InputStream.nullInputStream(), null, null ).body();
		}

		@Override
		public byte[] contentBytes() {
			return new byte[0];
		}

		@Override
		public InputStream contentStream() {
			return InputStream.nullInputStream();
		}

		@Override
		public String remoteAddress() {
			return null;
		}

		@Override
		public NGContext context() {
			return _context;
		}

		@Override
		public void _setContext( final NGContext context ) {
			_context = context;
		}
	}

	/**
	 * A context bound directly to the given session, so request handling never touches cookies or the session store.
	 */
	public static class TestContext extends NGContext {

		private final NGSession _testSession;

		public TestContext( final NGRequest request, final NGSession session ) {
			super( request );
			_testSession = session;
		}

		@Override
		public NGSession session() {
			return _testSession;
		}

		@Override
		public NGSession existingSession() {
			return _testSession;
		}

		@Override
		public boolean hasSession() {
			return true;
		}
	}

	/**
	 * @return A new TestPage rendering the given marker string, born with a throwaway context (request handling replaces a page's context anyway)
	 */
	public static TestPage newPage( final String marker ) {
		final TestRequest birthRequest = new TestRequest( "/no/birth", Map.of() );
		return new TestPage( new TestContext( birthRequest, new NGSession() ), marker );
	}

	/**
	 * Pushes a component action request for the given URI through NGComponentRequestHandler against the given session.
	 *
	 * @param session The session whose page cache the request works with
	 * @param uri A component action URI, e.g. "/no/1.0" (contextID 1, senderID 0)
	 * @param formValues The request's form values (an empty map means the takeValuesFromRequest phase is skipped)
	 */
	public static NGResponse handle( final NGSession session, final String uri, final Map<String, List<String>> formValues ) {
		final TestRequest request = new TestRequest( uri, formValues );

		// The context registers itself with the request (request.setContext) in it's constructor
		new TestContext( request, session );

		return new NGComponentRequestHandler().handleRequest( request );
	}
}
