package streaming;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.TargetDataLine;

public class Input {
	/** 20 ms de audio: 160 muestras de 16 bits a 8 kHz. */
	public static final int BUFFERSIZE = 320;
	public static final AudioFormat FORMATO = new AudioFormat(8000.0f, 16, 1, true, true);
	TargetDataLine microphone;
	public Input()
	{
		try{
		    DataLine.Info info = new DataLine.Info(TargetDataLine.class, FORMATO);
		    microphone = (TargetDataLine)AudioSystem.getLine(info);
		    microphone.open(FORMATO);
		    microphone.start();
		}
		catch(LineUnavailableException | IllegalArgumentException e){
		    microphone = null;
		    e.printStackTrace();
		}
	}
	public void stop()
	{
		if (microphone != null) microphone.close();
	}
	/** Devuelve 20 ms de PCM 16 bits big-endian, o null si no hay micrófono. */
	public byte[] getAudio()
	{
		if (microphone == null) return null;
	    byte[] data = new byte[BUFFERSIZE];
	    int bytesRead=0;
        while(bytesRead<BUFFERSIZE){
        	int n = microphone.read(data, bytesRead, data.length-bytesRead);
        	if (n <= 0 && !microphone.isOpen()) return null;
        	bytesRead += Math.max(n, 0);
        }
	    return data;
	}
}
