package streaming;

import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;

public class Output {
	/** Buffer del altavoz: 0,5 s. */
	private static final int BUFFER = 8000;
	/** Si hay más de 0,25 s encolados se descarta audio para no acumular retardo. */
	private static final int MAX_COLA = 4000;
    SourceDataLine speakers;
	public Output()
	{
		try{
		    DataLine.Info dataLineInfo = new DataLine.Info(SourceDataLine.class, Input.FORMATO);
	        speakers = (SourceDataLine) AudioSystem.getLine(dataLineInfo);
	        speakers.open(Input.FORMATO, BUFFER);
	        speakers.start();
	    }
		catch(LineUnavailableException | IllegalArgumentException e){
			speakers = null;
		    e.printStackTrace();
		}
	}
	/** Reproduce PCM 16 bits big-endian sin bloquear más de lo necesario. */
	public void play(byte[] audio)
	{
		if (speakers == null) return;
		int encolado = speakers.getBufferSize() - speakers.available();
		if (encolado > MAX_COLA) return;
		speakers.write(audio, 0, audio.length);
	}
	public void stop()
	{
		if (speakers == null) return;
		speakers.drain();
		speakers.close();
	}
}
