package ng.adaptor.java;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.InterruptedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

import ng.appserver.http.NGResponse;
import ng.appserver.http.NGResponses;

/**
 * Streaming responses, written by the adaptor to a client
 */
public class TestNGAdaptorJavaStreaming {

	private HttpServer _server;

	@AfterEach
	public void stop() {
		if( _server != null ) {
			_server.stop( 0 );
		}
	}

	@Test
	public void aStreamWithoutALengthIsSentAsItsRead() {
		assertTimeoutPreemptively( Duration.ofSeconds( 10 ), () -> {
			final Feed feed = new Feed();
			final CompletableFuture<HttpResponse<InputStream>> pending = HttpClient.newHttpClient().sendAsync( request( NGResponses.streaming( feed ) ), BodyHandlers.ofInputStream() );

			feed.send( "first\n" );
			final HttpResponse<InputStream> response = pending.get();
			assertTrue( response.headers().firstValue( "content-length" ).isEmpty() );

			try( final BufferedReader reader = new BufferedReader( new InputStreamReader( response.body(), StandardCharsets.UTF_8 ) )) {
				assertEquals( "first", reader.readLine() );
				feed.send( "second\n" );
				assertEquals( "second", reader.readLine() );
				feed.end();
				assertNull( reader.readLine() );
			}
		} );
	}

	@Test
	public void aStreamWithALengthIsSentWithIt() throws Exception {
		final HttpResponse<String> response = HttpClient.newHttpClient().send( request( NGResponses.streaming( new ByteArrayInputStream( "hello".getBytes() ), 5 ) ), BodyHandlers.ofString() );

		assertEquals( "5", response.headers().firstValue( "content-length" ).orElseThrow() );
		assertEquals( "hello", response.body() );
	}

	/**
	 * @return A request to a server that answers it with the given response
	 */
	private HttpRequest request( final NGResponse response ) throws IOException {
		_server = HttpServer.create( new InetSocketAddress( "127.0.0.1", 0 ), 0 );
		_server.setExecutor( Executors.newVirtualThreadPerTaskExecutor() );
		_server.createContext( "/", exchange -> {
			NGAdaptorJava.writeResponse( exchange, response );
			exchange.close();
		} );
		_server.start();

		return HttpRequest.newBuilder( URI.create( "http://127.0.0.1:%s/".formatted( _server.getAddress().getPort() ) ) ).build();
	}

	/**
	 * A stream the test feeds piece by piece. Reading blocks until the next piece arrives, and the stream ends once end() has been invoked.
	 */
	private static class Feed extends InputStream {

		private static final byte[] END = new byte[0];

		private final BlockingQueue<byte[]> _pieces = new LinkedBlockingQueue<>();
		private byte[] _piece = new byte[0];
		private int _position;

		void send( final String piece ) {
			_pieces.add( piece.getBytes( StandardCharsets.UTF_8 ) );
		}

		void end() {
			_pieces.add( END );
		}

		@Override
		public int read() throws IOException {
			final byte[] b = new byte[1];
			return read( b, 0, 1 ) == -1 ? -1 : b[0] & 0xff;
		}

		@Override
		public int read( final byte[] buffer, final int offset, final int length ) throws IOException {
			if( _piece != END && _position == _piece.length ) {
				try {
					_piece = _pieces.take();
					_position = 0;
				}
				catch( final InterruptedException e ) {
					throw new InterruptedIOException();
				}
			}

			if( _piece == END ) {
				return -1;
			}

			final int count = Math.min( length, _piece.length - _position );
			System.arraycopy( _piece, _position, buffer, offset, count );
			_position += count;
			return count;
		}
	}
}
