package pmr;

import java.io.BufferedReader;
import java.io.DataInputStream;
import java.io.FileReader;
import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Hashtable;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.swing.JOptionPane;
import javax.swing.Timer;

import pmr.PMR.Estado;
import pmr.PMR.Mensajes;
import pmr.PMR.Modo;
import streaming.G711;
import streaming.Input;
import streaming.Output;
import streaming.Protocolo;
import streaming.Protocolo.Trama;

public class Client {
	volatile Socket client;
	int canalconectado = -1;
	PMR pmr;
	volatile DataInputStream in;
	volatile OutputStream out;
	Output audioOut;
	Hashtable<Integer, String> ips = new Hashtable<>();
	boolean p2p = false;
	/** Se está transmitiendo (mensaje, texto o audio): luz CON. */
	private final AtomicBoolean enviando = new AtomicBoolean(false);
	/** Hasta cuándo se considera ocupado el canal: luz OC. */
	private volatile long ocupadoHasta;
	/** Id de la llamada recibida en curso, o -1. */
	volatile int llamada = -1;

	Client(PMR pmr)
	{
		this.pmr = pmr;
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
    					ips.put(Integer.parseInt(canal.trim()), ip);
    				}
				}
	    		line = bufferedReader.readLine();
			}
		} catch (Exception e) {
			e.printStackTrace();
		}
		if (ips.isEmpty())
		{
			String ip = JOptionPane.showInputDialog("IP a la que conectarse");
			p2p = true;
			for (int i=0; i<100; i++)
			{
				ips.put(i, ip);
			}
		}
		new Timer(500, (arg0) -> {new Thread(() -> {update();}).start();}).start();
		new Timer(10000, (arg0) -> {new Thread(() -> {alive();}).start();}).start();
		new Thread(() -> {while(true) recibirMensaje();}).start();
	}
	synchronized void update()
	{
		if (pmr.canal == -1 || pmr.modo == Modo.C)
		{
			canalconectado = -1;
		}
		else if (pmr.canal != canalconectado)
		{
			try {
				if (client != null) client.close();
				Socket s = new Socket(ips.getOrDefault(pmr.canal, "127.0.0.1"), p2p ? (48300 + pmr.canal) : 48301);
				in = new DataInputStream(s.getInputStream());
				out = s.getOutputStream();
				out.write(new byte[] {(byte)pmr.canal,(byte)1});
				client = s;
				canalconectado = pmr.canal;
				alive();
			} catch (IOException e) {
				desconectar();
				e.printStackTrace();
			}
		}
	}
	private void desconectar()
	{
		client = null;
		canalconectado = -1;
		ocupadoHasta = 0;
	}
	public boolean conectado()
	{
		Socket s = client;
		return s != null && s.isConnected();
	}
	public boolean rf()
	{
		 return pmr.canal>=0 && !conectado();
	}
	public boolean ocupado()
	{
		return conectado() && System.currentTimeMillis() < ocupadoHasta;
	}
	public boolean con()
	{
		if (conectado() && enviando.get()) return true;
		if (pmr.estado == Estado.MensajeEnviado) return (System.currentTimeMillis()/500)%2==0;
		return false;
	}
	/**
	 * Envía una trama de datos simulando la velocidad del canal lento.
	 * Devuelve false si ya se está transmitiendo o no hay conexión; el PMR
	 * reintenta.
	 */
	private boolean enviar(int tipo, byte[] datos)
	{
		if (pmr.ntren < 0) return false;
		if (!enviando.compareAndSet(false, true)) return false;
		try {
			OutputStream o = out;
			if (client == null || o == null) return false;
			Thread.sleep(Protocolo.retardo(tipo, datos));
			Protocolo.escribir(o, tipo, pmr.ntren, 0, datos);
			return true;
		} catch (IOException e) {
			desconectar();
			e.printStackTrace();
			return false;
		} catch (InterruptedException e) {
			return false;
		} finally {
			enviando.set(false);
		}
	}
	public boolean enviarMensaje(Mensajes mensaje)
	{
		return enviar(Protocolo.MENSAJE, new byte[]{(byte)mensaje.getId()});
	}
	public boolean enviarTexto(String texto)
	{
		byte[] tb = texto.getBytes(StandardCharsets.UTF_8);
		if (tb.length > 255) tb = Arrays.copyOf(tb, 255);
		return enviar(Protocolo.TEXTO, tb);
	}
	private boolean enLlamada(int id)
	{
		return pmr.estado == Estado.ComunicacionEstablecida && pmr.descolgado && llamada == id;
	}
	/** Transmite el micrófono mientras el teléfono esté descolgado en la llamada actual. */
	public void enviarAudio()
	{
		int id = llamada;
		while (!enviando.compareAndSet(false, true))
		{
			if (!enLlamada(id)) return;
			try {
				Thread.sleep(50);
			} catch (InterruptedException e) {
				return;
			}
		}
		Input mic = new Input();
		try {
			OutputStream o = out;
			if (o == null) return;
			while (enLlamada(id))
			{
				byte[] pcm = mic.getAudio();
				if (pcm == null) {
					// Sin micrófono: se sigue escuchando hasta colgar.
					Thread.sleep(100);
					continue;
				}
				Protocolo.escribir(o, Protocolo.AUDIO, pmr.ntren, id, G711.codificar(pcm));
			}
			Protocolo.escribir(o, Protocolo.FIN_LLAMADA, pmr.ntren, id, null);
		} catch (IOException e) {
			desconectar();
			e.printStackTrace();
		} catch (InterruptedException e) {
		} finally {
			enviando.set(false);
			mic.stop();
		}
	}
	public void alive()
	{
		if (client == null) return;
		enviar(Protocolo.ALIVE, null);
	}
	private void cerrarAudio()
	{
		if (audioOut != null)
		{
			audioOut.stop();
			audioOut = null;
		}
	}
	private static boolean esLlamada(Mensajes m)
	{
		return m == Mensajes.Hable || m == Mensajes.HableConPMovil || m == Mensajes.LlamadaGeneral || m == Mensajes.ConexionMegafonia;
	}
	/** Termina la llamada en curso, si la hay, y vuelve al estado normal. */
	private void terminarLlamada()
	{
		cerrarAudio();
		llamada = -1;
		if (pmr.estado == Estado.ComunicacionEstablecida || pmr.estado == Estado.ComunicacionRecibida)
		{
			pmr.mensaje_recibido = null;
			pmr.estado = Estado.Normal;
			pmr.descolgado = false;
		}
	}
	void recibirMensaje()
	{
		DataInputStream entrada = in;
		if (client == null || entrada == null)
		{
			try {
				Thread.sleep(500);
			} catch (InterruptedException e) {
			}
			return;
		}
		Trama t;
		try {
			t = Protocolo.leer(entrada);
		} catch (IOException e) {
			if (entrada == in) desconectar();
			e.printStackTrace();
			return;
		}
		boolean paraMi = t.tren == pmr.ntren || t.tren == Protocolo.TREN_TODOS;
		switch (t.tipo) {
		case Protocolo.OCUPADO:
			ocupadoHasta = System.currentTimeMillis() + Protocolo.entero(t.datos);
			break;
		case Protocolo.AUDIO:
			ocupadoHasta = Math.max(ocupadoHasta, System.currentTimeMillis() + 300);
			if (!paraMi || t.llamada != llamada) break;
			if ((pmr.estado == Estado.ComunicacionEstablecida && pmr.descolgado) || pmr.estado == Estado.ComunicacionRecibida)
			{
				if (audioOut == null) audioOut = new Output();
				audioOut.play(G711.decodificar(t.datos));
			}
			break;
		case Protocolo.FIN_LLAMADA:
			if (paraMi && t.llamada == llamada)
			{
				terminarLlamada();
				pmr.updateState();
			}
			break;
		case Protocolo.MENSAJE:
			if (!paraMi || t.datos.length < 1) break;
			int id = t.datos[0] & 0xFF;
			if (id >= Mensajes.values().length) break;
			Mensajes m = Mensajes.fromId(id);
			terminarLlamada();
			if (esLlamada(m)) llamada = t.llamada;
			pmr.mensajeRecibido(m);
			break;
		case Protocolo.TEXTO:
			if (!paraMi) break;
			terminarLlamada();
			pmr.textoRecibido(new String(t.datos, StandardCharsets.UTF_8));
			break;
		default:
			break;
		}
	}
}
