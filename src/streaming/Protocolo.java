package streaming;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;

/**
 * Protocolo de tramas PCR <-> PMR.
 *
 * Cada trama:  [tipo:1][tren:3][llamada:2][longitud:2][datos:longitud]
 * (todos los enteros en big-endian).
 *
 * Al llevar la longitud en la cabecera, cualquier receptor (incluido el
 * servidor central) puede delimitar las tramas y saltar las que no entienda
 * sin perder la sincronía del flujo.
 */
public final class Protocolo {
	private Protocolo() {}

	/** Tren destino/origen que significa "todos los trenes del canal". */
	public static final int TREN_TODOS = 0xFFFFFF;

	/** Mensaje predefinido. datos = [id del mensaje]. En Hable/LlamadaGeneral, llamada = id de la llamada. */
	public static final int MENSAJE = 1;
	/** Texto libre. datos = texto en UTF-8. */
	public static final int TEXTO = 2;
	/** Señal de vida del PMR. Sin datos. */
	public static final int ALIVE = 3;
	/** Audio de la llamada indicada. datos = muestras G.711 ley mu, 8 kHz. */
	public static final int AUDIO = 4;
	/** Fin de la llamada indicada. Sin datos. */
	public static final int FIN_LLAMADA = 5;
	/** Aviso de canal de datos ocupado. datos = duración en ms (4 bytes). */
	public static final int OCUPADO = 6;

	public static final int CABECERA = 8;
	public static final int MAX_DATOS = 0xFFFF;

	/** Velocidad simulada del canal de datos: ms por byte del formato antiguo. */
	public static final int MS_POR_BYTE = 300;

	public static final class Trama {
		public final int tipo;
		public final int tren;
		public final int llamada;
		public final byte[] datos;

		Trama(int tipo, int tren, int llamada, byte[] datos) {
			this.tipo = tipo;
			this.tren = tren;
			this.llamada = llamada;
			this.datos = datos;
		}
	}

	/**
	 * Escribe una trama completa de una sola vez. Se sincroniza sobre el
	 * flujo para que tramas de hilos distintos (audio y mensajes) nunca se
	 * entremezclen.
	 */
	public static void escribir(OutputStream out, int tipo, int tren, int llamada, byte[] datos) throws IOException {
		if (datos == null) datos = new byte[0];
		if (datos.length > MAX_DATOS) throw new IOException("Trama demasiado larga: " + datos.length);
		byte[] t = new byte[CABECERA + datos.length];
		t[0] = (byte) tipo;
		t[1] = (byte) (tren >> 16);
		t[2] = (byte) (tren >> 8);
		t[3] = (byte) tren;
		t[4] = (byte) (llamada >> 8);
		t[5] = (byte) llamada;
		t[6] = (byte) (datos.length >> 8);
		t[7] = (byte) datos.length;
		System.arraycopy(datos, 0, t, CABECERA, datos.length);
		synchronized (out) {
			out.write(t);
			out.flush();
		}
	}

	/** Lee una trama completa. Lanza EOFException si se cierra la conexión. */
	public static Trama leer(DataInputStream in) throws IOException {
		byte[] c = new byte[CABECERA];
		in.readFully(c);
		int tipo = c[0] & 0xFF;
		int tren = ((c[1] & 0xFF) << 16) | ((c[2] & 0xFF) << 8) | (c[3] & 0xFF);
		int llamada = ((c[4] & 0xFF) << 8) | (c[5] & 0xFF);
		int longitud = ((c[6] & 0xFF) << 8) | (c[7] & 0xFF);
		byte[] datos = new byte[longitud];
		in.readFully(datos);
		return new Trama(tipo, tren, llamada, datos);
	}

	/**
	 * Tiempo que tardaba una trama de datos en el canal lento original, que
	 * enviaba un byte cada 300 ms: 3 de tren + 1 de código, y para textos
	 * además 1 de longitud + el texto.
	 */
	public static long retardo(int tipo, byte[] datos) {
		int bytes = 4;
		if (tipo == TEXTO) bytes += 1 + datos.length;
		return (long) bytes * MS_POR_BYTE;
	}

	public static byte[] entero(int v) {
		return new byte[] {(byte) (v >> 24), (byte) (v >> 16), (byte) (v >> 8), (byte) v};
	}

	public static int entero(byte[] b) {
		if (b.length < 4) return 0;
		return ((b[0] & 0xFF) << 24) | ((b[1] & 0xFF) << 16) | ((b[2] & 0xFF) << 8) | (b[3] & 0xFF);
	}
}
