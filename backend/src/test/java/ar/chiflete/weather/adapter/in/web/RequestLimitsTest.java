package ar.chiflete.weather.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import ar.chiflete.weather.adapter.in.web.RequestLimits.BoundedInputStream;

/**
 * Piezas del límite de contenido (005, FR-020, FR-021): la lectura acotada y el rechazo por el tamaño
 * declarado. Que se cumplan con un servidor real, en el contrato de {@code BoundedContentContractTest}.
 */
class RequestLimitsTest {

    private static final int LIMIT = 1024;

    /** Un flujo infinito de espacios que cuenta cuántos bytes le han pedido. */
    private static final class Endless extends InputStream {
        final AtomicLong served = new AtomicLong();

        @Override
        public int read() {
            served.incrementAndGet();
            return ' ';
        }

        @Override
        public int read(byte[] buffer, int offset, int length) {
            served.addAndGet(length);
            java.util.Arrays.fill(buffer, offset, offset + length, (byte) ' ');
            return length;
        }
    }

    @Test
    @DisplayName("Un contenido de exactamente el límite se lee entero y termina con fin de flujo (005, FR-020)")
    void exactlyTheLimitIsRead() throws IOException {
        InputStream bounded = new BoundedInputStream(new ByteArrayInputStream(new byte[LIMIT]), LIMIT);

        assertThat(bounded.readAllBytes()).hasSize(LIMIT);
    }

    @Test
    @DisplayName("Un byte de más corta la lectura con ContentTooLargeException (005, FR-020)")
    void oneByteMoreFails() {
        InputStream bounded = new BoundedInputStream(new ByteArrayInputStream(new byte[LIMIT + 1]), LIMIT);

        assertThatThrownBy(bounded::readAllBytes).isInstanceOf(ContentTooLargeException.class);
    }

    @Test
    @DisplayName("Con un flujo interminable, pide como mucho el límite más un byte, lea como lea (005, FR-021, SC-005)")
    void neverReadsFarBeyondTheLimit() {
        Endless endless = new Endless();
        InputStream bounded = new BoundedInputStream(endless, LIMIT);

        assertThatThrownBy(() -> bounded.read(new byte[64 * 1024], 0, 64 * 1024))
                .isInstanceOf(ContentTooLargeException.class);
        assertThat(endless.served.get()).isEqualTo(LIMIT + 1);

        Endless byByte = new Endless();
        InputStream singles = new BoundedInputStream(byByte, LIMIT);
        assertThatThrownBy(() -> {
            while (true) {
                singles.read();
            }
        }).isInstanceOf(ContentTooLargeException.class);
        assertThat(byByte.served.get()).isEqualTo(LIMIT + 1);

        Endless skipped = new Endless();
        InputStream skipping = new BoundedInputStream(skipped, LIMIT);
        assertThatThrownBy(() -> {
            while (true) {
                skipping.skip(1_000_000);
            }
        }).isInstanceOf(ContentTooLargeException.class);
        assertThat(skipped.served.get()).isEqualTo(LIMIT + 1);
    }

    @Test
    @DisplayName("skip con un número cero o negativo no salta nada y devuelve 0, como pide InputStream.skip (005, FR-021)")
    void skipWithNothingToSkipReturnsZero() throws IOException {
        InputStream bounded = new BoundedInputStream(new ByteArrayInputStream(new byte[10]), LIMIT);

        assertThat(bounded.skip(0)).isZero();
        assertThat(bounded.skip(-5)).isZero();
        assertThat(bounded.skip(Long.MIN_VALUE)).isZero();
        assertThat(bounded.readAllBytes()).as("no se consumió nada").hasSize(10);
    }

    @Test
    @DisplayName("El exceso se reconoce aunque el lector lo envuelva en otra excepción (005, FR-020, FR-080)")
    void theExcessIsRecognizedThroughWrappers() {
        assertThat(ContentTooLargeException.isCausedBy(
                new IllegalStateException(new RuntimeException(new ContentTooLargeException())))).isTrue();
        assertThat(ContentTooLargeException.isCausedBy(new IOException("otra cosa"))).isFalse();
        assertThat(ContentTooLargeException.isCausedBy(null)).isFalse();
    }

    @Test
    @DisplayName("Un tamaño declarado mayor que el límite se rechaza con 413 y detiene la petición (005, FR-020, FR-021)")
    void declaredSizeOverTheLimitIsRejected() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/nearest-city");
        request.setContent(new byte[LIMIT + 1]);
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean proceeds = new RequestLimits().preHandle(request, response, new Object());

        assertThat(proceeds).isFalse();
        assertThat(response.getStatus()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE.value());
        assertThat(response.getContentAsString()).isEqualTo("{\"code\":\"INVALID_REQUEST\"}");
        assertThat(response.getHeader("Connection")).isEqualTo("close");
        assertThat(response.isCommitted()).as("entregada sin esperar el contenido").isTrue();
    }

    @Test
    @DisplayName("El tamaño del límite y el desconocido siguen su curso (005, FR-020)")
    void theLimitAndUnknownSizeProceed() throws Exception {
        MockHttpServletRequest exact = new MockHttpServletRequest("POST", "/api/v1/nearest-city");
        exact.setContent(new byte[LIMIT]);
        MockHttpServletRequest unknown = new MockHttpServletRequest("POST", "/api/v1/nearest-city");
        unknown.addHeader("Transfer-Encoding", "chunked");

        assertThat(new RequestLimits().preHandle(exact, new MockHttpServletResponse(), new Object())).isTrue();
        assertThat(new RequestLimits().preHandle(unknown, new MockHttpServletResponse(), new Object())).isTrue();
    }
}
