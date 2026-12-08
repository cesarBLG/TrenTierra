package pcr;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Dictionary;
import java.util.HashMap;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;

import pcr.gui.BotonPCR;
import pcr.gui.PanelPCR;
import pmr.PMR.Mensajes;
import pmr.gui.BotonTT;
import streaming.Protocolo;

public class PCR {
	Server server;
	PanelPCR panel;
	int canal;
	public HashMap<Integer, Long> listatrenes = new HashMap<>();
	volatile boolean hablando;
	volatile boolean llamadaGeneral = false;
	/** Id de la llamada en curso del PCR, o -1. */
	volatile int llamada = -1;
	/** Tren de la llamada en curso (TREN_TODOS en llamada general). */
	volatile int trenLlamada = -1;
	int hable_pm1=-1;
	int hable_pm2=-1;
	public static void main(String args[])
	{
		new PCR();
	}
	HashMap<Mensajes, String> mensajes_tren = new HashMap<>();
	HashMap<Mensajes, String> mensajes_ctc = new HashMap<>();
	PCR()
	{
		canal = Integer.parseInt(JOptionPane.showInputDialog("Numero de canal"));
		server = new Server(this);
		panel = new PanelPCR(this);
		panel.setTitle("Puesto central. Canal "+canal);
		mensajes_tren.put(Mensajes.PidoHablar, "PIDO HABLAR");
		mensajes_tren.put(Mensajes.EntroBanda, "ENTRO BANDA");
		mensajes_tren.put(Mensajes.ConformeTren, "CONFORME");
		mensajes_tren.put(Mensajes.DetenidoSenal, "DETENIDO ANTE SEÑAL");
		mensajes_tren.put(Mensajes.DetenidoTren, "DETENIDO TREN");
		mensajes_tren.put(Mensajes.SigoMarcha, "SIGO MARCHA");
		mensajes_tren.put(Mensajes.AveriaIF, "AVERIA IF");
		mensajes_tren.put(Mensajes.Incidencia, "INCIDENCIA");
		mensajes_tren.put(Mensajes.ServicioExterior, "SERVICIO EXTERIOR");
		mensajes_tren.put(Mensajes.PeticionVia, "PETICION VIA");
		mensajes_tren.put(Mensajes.LlegadaPunto, "LLEGADA A UN PUNTO");
		mensajes_tren.put(Mensajes.SalidaPunto, "SALIDA DE UN PUNTO");
		mensajes_tren.put(Mensajes.PeticionManiobra, "PETICION MANIOBRA");
		mensajes_tren.put(Mensajes.FinManiobra, "FIN DE MANIOBRA");
		mensajes_tren.put(Mensajes.Emergencia, "EMERGENCIA");
        // Mensajes CTC
        mensajes_ctc.put(Mensajes.Hable, "HABLE");
        mensajes_ctc.put(Mensajes.SupresionParada, "SUPRESION PARADA");
        mensajes_ctc.put(Mensajes.ConexionMegafonia, "CONEXION MEGAGONIA");
        mensajes_ctc.put(Mensajes.ReduzcaMarcha, "REDUZCA MARCHA");
        mensajes_ctc.put(Mensajes.AutModC, "AUTOZIZADO MODO C");
        mensajes_ctc.put(Mensajes.AtentoSeñal, "ATENTO A SEÑAL");
        mensajes_ctc.put(Mensajes.BajePantografo, "BAJE PANTOGRAFO");
        mensajes_ctc.put(Mensajes.SubaPantografo, "SUBA PANTOGRAFO");
        mensajes_ctc.put(Mensajes.AltoUrgente, "ALTO URGENTE");
        mensajes_ctc.put(Mensajes.AtPasoNivel, "ATENTO PASO NIVEL");
        mensajes_ctc.put(Mensajes.ConcesionVia, "CONCESION VIA");
        mensajes_ctc.put(Mensajes.ConcesionManiobra, "CONCESION MANIOBRA");
        mensajes_ctc.put(Mensajes.ConformeTierra, "CONFORME");
        mensajes_ctc.put(Mensajes.HableConPMovil, "HABLE CON PUESTO MOVIL");
        mensajes_ctc.put(Mensajes.LlamadaGeneral, "LLAMADA GENERAL");
	}
	public synchronized void enviarMensaje(Mensajes mensaje, int tren)
	{
		if (mensaje == Mensajes.LlamadaGeneral)
		{
			if (llamadaGeneral)
			{
				finalizarLlamada();
			}
			else
			{
				finalizarLlamada();
				llamadaGeneral = true;
				iniciarLlamada(mensaje, Protocolo.TREN_TODOS, "Llamada general");
			}
		}
		else
		{
			if (mensaje == Mensajes.Hable)
			{
				if (hablando)
				{
					finalizarLlamada();
					return;
				}
				iniciarLlamada(mensaje, tren, "Hable");
			}
			else
			{
				server.enviarMensaje(mensaje, tren);
			}
            panel.textLlamadaSal.append("[" + getTime() + "] Canal " + canal + " Tren " + tren + ": " + mensajes_ctc.get(mensaje) + "\r\n");
		}
	}
	/** Abre una llamada: deja habilitado solo el botón que la cuelga y empieza a enviar audio. */
	private void iniciarLlamada(Mensajes mensaje, int tren, String boton)
	{
		hablando = true;
		trenLlamada = tren;
		llamada = server.nuevaLlamada();
		habilitarBotones(boton);
		server.iniciarLlamada(mensaje, tren, llamada);
	}
	/** Cuelga la llamada en curso, si la hay, y lo notifica a los PMR. */
	synchronized void finalizarLlamada()
	{
		int id = llamada;
		llamadaGeneral = hablando = false;
		llamada = -1;
		habilitarBotones(null);
		if (id != -1) server.finalizarLlamada(trenLlamada, id);
		trenLlamada = -1;
	}
	/** El PMR ha colgado. */
	synchronized void finLlamadaRemota(int tren, int id)
	{
		if (id != llamada || tren != trenLlamada || llamadaGeneral) return;
		finalizarLlamada();
		panel.textLlamadaEnt.append("[" + getTime() + "] Canal " + canal + " Tren " + tren + ": FIN DE LLAMADA\r\n");
	}
	/** Con null habilita todos los botones; si no, solo el del texto indicado. */
	private void habilitarBotones(String soloEste)
	{
		SwingUtilities.invokeLater(() -> {
			for (BotonPCR b : panel.botones)
			{
				b.setEnabled(soloEste == null || soloEste.equals(b.getText()));
			}
		});
	}
	public synchronized void mensajeRecibido(Mensajes mensaje, int tren)
	{
		//BotonTT.playSound("pop-6.wav"); // Localizacionn sonido: https://creatorassets.com/a/pop-sound-effects
		BotonTT.playSound("TT_Aviso.wav");
		//JOptionPane.showMessageDialog(null, "Canal "+canal+" Tren "+tren+": "+mensajes_tren.get(mensaje));
		panel.textLlamadaEnt.append( "[" + getTime() + "] Canal " + canal + " Tren " + tren + ": " + mensajes_tren.get(mensaje) + "\r\n");
		if (mensaje == Mensajes.Emergencia)
		{
			finalizarLlamada();
			enviarMensaje(Mensajes.Hable, tren);
		}
		//panel.display.setText();
	}
	public void enviarTexto(String texto, int tren)
	{
		server.enviarTexto(texto, tren);
        panel.textLlamadaSal.append("[" + getTime() + "] Canal " + canal + " Tren " + tren + ": " + texto.toUpperCase() + "\r\n");
	}
	public void textoRecibido(String texto, int tren)
	{
        panel.textLlamadaEnt.append( "[" + getTime() + "] Canal " + canal + " Tren " + tren + ": " + texto + "\r\n");
	}
	private String getTime(){
        LocalTime time = LocalTime.now(); // Gets the current time
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("HH:mm:ss");
       
        return  time.format(formatter);
    }
}
