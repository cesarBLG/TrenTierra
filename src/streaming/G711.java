package streaming;

/**
 * Códec G.711 ley mu (ITU-T G.711): 16 bits lineales <-> 8 bits.
 * Reduce el audio de 128 kbit/s a 64 kbit/s a 8 kHz.
 */
public final class G711 {
	private G711() {}

	private static final int BIAS = 0x84;
	private static final int CLIP = 32635;
	private static final short[] DECODIFICAR = new short[256];

	static {
		for (int i = 0; i < 256; i++) {
			int u = ~i & 0xFF;
			int signo = u & 0x80;
			int exponente = (u >> 4) & 0x07;
			int mantisa = u & 0x0F;
			int muestra = (((mantisa << 3) + BIAS) << exponente) - BIAS;
			DECODIFICAR[i] = (short) (signo != 0 ? -muestra : muestra);
		}
	}

	public static byte codificar(int muestra) {
		int signo = (muestra >> 8) & 0x80;
		if (signo != 0) muestra = -muestra;
		if (muestra > CLIP) muestra = CLIP;
		muestra += BIAS;
		int exponente = 7;
		for (int mascara = 0x4000; (muestra & mascara) == 0 && exponente > 0; mascara >>= 1) exponente--;
		int mantisa = (muestra >> (exponente + 3)) & 0x0F;
		return (byte) ~(signo | (exponente << 4) | mantisa);
	}

	public static short decodificar(byte u) {
		return DECODIFICAR[u & 0xFF];
	}

	/** PCM 16 bits con signo big-endian -> ley mu (la mitad de bytes). */
	public static byte[] codificar(byte[] pcm) {
		byte[] u = new byte[pcm.length / 2];
		for (int i = 0; i < u.length; i++) {
			int muestra = (short) (((pcm[2 * i] & 0xFF) << 8) | (pcm[2 * i + 1] & 0xFF));
			u[i] = codificar(muestra);
		}
		return u;
	}

	/** Ley mu -> PCM 16 bits con signo big-endian. */
	public static byte[] decodificar(byte[] u) {
		byte[] pcm = new byte[u.length * 2];
		for (int i = 0; i < u.length; i++) {
			short muestra = decodificar(u[i]);
			pcm[2 * i] = (byte) (muestra >> 8);
			pcm[2 * i + 1] = (byte) muestra;
		}
		return pcm;
	}
}
