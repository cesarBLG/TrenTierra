package pcr;

import java.io.BufferedReader;
import java.io.DataInputStream;
import java.io.FileReader;
import java.io.IOException;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import pmr.PMR.Mensajes;
import streaming.G711;
import streaming.Input;
import streaming.Output;
import streaming.Protocolo;
import streaming.Protocolo.Trama;

public class Server {
	private static class Conexion {
		final Socket socket;
		final DataInputStream in;
		final OutputStream out;
		Conexion(Socket socket) throws IOException {
			this.socket = socket;
			this.in = new DataInputStream(socket.getInputStream());
			this.out = socket.getOutputStream();
		}
	}

	private final List<Conexion> conexiones = new CopyOnWriteArrayList<>();
	/** Cola de envío de datos: los mensajes salen en orden y uno tras otro, sin descartarse. */
	private final ExecutorService cola = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "PCR-envio");
		t.setDaemon(true);
		return t;
	});
	String ip = "local";
	PCR pcr;

	private Output audioOut;
	/** Tren cuyo audio se escucha cuando no hay llamada del PCR en curso (p.ej. HableConPMovil). */
	private int trenAudio = -1;
	private int siguienteLlamada = 1;

	Server(PCR pcr)
	{
		this.pcr = pcr;
		try (BufferedReader bufferedReader = new BufferedReader(new FileReader("pmr_ips.ini")))
		{
			String line = bufferedReader.readLine();
			while (line != null)
			{
				String[] token = line.trim().split("=");
				if (token.length == 2)
				{
					String ip = token[0].trim();
    				String[] canales = token[1].trim().split(",");
    				for (String canal : canales)
    				{
    					if (Integer.parseInt(canal.trim()) == pcr.canal)
    					{
    						this.ip = ip;
    						break;
    					}
    				}
				}
	    		line = bufferedReader.readLine();
			}
		} catch (Exception e) {
			e.printStackTrace();
		}
		new Thread(() -> {
			if (ip.equals("local")) escucharLocal();
			else conectarCentral();
		}).start();
	}

	/** Modo punto a punto: los PMR se conectan directamente a este PCR. */
	private void escucharLocal()
	{
		try (ServerSocket ss = new ServerSocket(48300+pcr.canal)) {
			while(true)
			{
				Socket s = ss.accept();
				new Thread(() -> {
					try {
						Conexion c = new Conexion(s);
						if (c.in.read() != pcr.canal || c.in.read() != 1) {
							s.close();
							return;
						}
						conexiones.add(c);
						atender(c);
					} catch (IOException e) {
						e.printStackTrace();
					}
				}).start();
			}
		} catch (IOException e) {
			e.printStackTrace();
		}
	}

	/** Modo servidor central: este PCR se conecta a server_tt. */
	private void conectarCentral()
	{
		while(true)
		{
			try {
				Socket s = new Socket(ip, 48301);
				Conexion c = new Conexion(s);
				c.out.write(new byte[] {(byte)pcr.canal, (byte)0});
				conexiones.add(c);
				atender(c);
			} catch (IOException e) {
				e.printStackTrace();
			}
			try {
				Thread.sleep(500);
			} catch (InterruptedException e) {
				return;
			}
		}
	}

	private void atender(Conexion c)
	{
		try {
			while (true) procesar(Protocolo.leer(c.in));
		} catch (IOException e) {
			cerrar(c);
		}
	}

	private void cerrar(Conexion c)
	{
		conexiones.remove(c);
		try {
			c.socket.close();
		} catch (IOException e) {}
	}

	private void procesar(Trama t)
	{
		switch (t.tipo) {
		case Protocolo.MENSAJE:
			if (t.datos.length < 1) return;
			int id = t.datos[0] & 0xFF;
			if (id >= Mensajes.values().length) return;
			pcr.mensajeRecibido(Mensajes.fromId(id), t.tren);
			break;
		case Protocolo.TEXTO:
			pcr.textoRecibido(new String(t.datos, StandardCharsets.UTF_8), t.tren);
			break;
		case Protocolo.ALIVE:
			pcr.listatrenes.put(t.tren, System.currentTimeMillis());
			break;
		case Protocolo.AUDIO:
			reproducir(t);
			break;
		case Protocolo.FIN_LLAMADA:
			synchronized (this) {
				if (t.tren == trenAudio) cerrarAudio();
			}
			pcr.finLlamadaRemota(t.tren, t.llamada);
			break;
		default:
			// Tipo desconocido u OCUPADO: se ignora sin perder la sincronía.
			break;
		}
	}

	private synchronized void reproducir(Trama t)
	{
		int activa = pcr.llamada;
		boolean aceptar;
		if (activa != -1) {
			aceptar = t.llamada == activa && t.tren == pcr.trenLlamada;
		} else {
			if (trenAudio == -1) trenAudio = t.tren;
			aceptar = t.tren == trenAudio;
		}
		if (!aceptar) return;
		if (audioOut == null) audioOut = new Output();
		audioOut.play(G711.decodificar(t.datos));
	}

	synchronized void cerrarAudio()
	{
		if (audioOut != null) {
			audioOut.stop();
			audioOut = null;
		}
		trenAudio = -1;
	}

	private void difundir(int tipo, int tren, int llamada, byte[] datos)
	{
		for (Conexion c : conexiones)
		{
			try {
				Protocolo.escribir(c.out, tipo, tren, llamada, datos);
			} catch (IOException e) {
				cerrar(c);
			}
		}
	}

	/** Envía una trama de datos simulando la velocidad del canal lento. */
	private void enviarDatos(int tipo, int tren, int llamada, byte[] datos)
	{
		cola.execute(() -> {
			long ms = Protocolo.retardo(tipo, datos);
			difundir(Protocolo.OCUPADO, Protocolo.TREN_TODOS, 0, Protocolo.entero((int) ms));
			try {
				Thread.sleep(ms);
			} catch (InterruptedException e) {
				return;
			}
			difundir(tipo, tren, llamada, datos);
		});
	}

	void enviarMensaje(Mensajes mensaje, int tren)
	{
		enviarDatos(Protocolo.MENSAJE, tren, 0, new byte[]{(byte)mensaje.getId()});
	}

	void enviarTexto(String texto, int tren)
	{
		byte[] tb = texto.getBytes(StandardCharsets.UTF_8);
		if (tb.length > 255) tb = java.util.Arrays.copyOf(tb, 255);
		enviarDatos(Protocolo.TEXTO, tren, 0, tb);
	}

	synchronized int nuevaLlamada()
	{
		int id = siguienteLlamada;
		siguienteLlamada = siguienteLlamada >= 0xFFFF ? 1 : siguienteLlamada + 1;
		return id;
	}

	/**
	 * Envía el mensaje que abre la llamada (Hable o LlamadaGeneral) y, cuando
	 * ya ha salido, empieza a transmitir audio hasta que la llamada termine.
	 */
	void iniciarLlamada(Mensajes mensaje, int tren, int llamada)
	{
		enviarDatos(Protocolo.MENSAJE, tren, llamada, new byte[]{(byte)mensaje.getId()});
		cola.execute(() -> new Thread(() -> transmitirAudio(tren, llamada), "PCR-audio").start());
	}

	void finalizarLlamada(int tren, int llamada)
	{
		cola.execute(() -> difundir(Protocolo.FIN_LLAMADA, tren, llamada, null));
		cerrarAudio();
	}

	private void transmitirAudio(int tren, int llamada)
	{
		if (pcr.llamada != llamada) return;
		Input in = new Input();
		try {
			while (pcr.llamada == llamada)
			{
				byte[] pcm = in.getAudio();
				if (pcm == null) break;
				difundir(Protocolo.AUDIO, tren, llamada, G711.codificar(pcm));
			}
		} finally {
			in.stop();
		}
	}
}
