package labyvoice;

import net.labymod.opus.OpusCodec;

import java.nio.ByteBuffer;
import java.nio.file.Files;

/** Sends a tone through the same conversion and Opus codec as real speech. */
public class SelfTest {
    public static void main(String[] args) throws Exception {
        OpusCodec.loadNative(Files.createTempDirectory("labyvoice").toFile());
        OpusCodec encoder = Voice.codec(), decoder = Voice.codec();
        byte[] silence = Voice.encode(encoder, 0, new short[Voice.FRAME]);
        assert silence.length > 8 : "LabyMod kicks for packets this small: " + silence.length;
        double re = 0, im = 0, energy = 0;
        int n = 0;
        for (int f = 0; f < 50; f++) {
            short[] in = new short[Voice.FRAME];
            for (int i = 0; i < in.length; i++) in[i] = (short) (12000 * Math.sin(2 * Math.PI * 440 * (f * in.length + i) / 48000));
            byte[] packet = Voice.encode(encoder, f, in);
            assert ByteBuffer.wrap(packet).getLong() == f : "sequence number missing";
            assert packet.length < 1024 : "packet too large";
            short[] out = Voice.decode(decoder, packet);
            assert out.length == in.length : "frame size " + out.length;
            if (f < 10) continue;
            for (short s : out) {
                double a = 2 * Math.PI * 440 * n++ / 48000;
                re += s * Math.cos(a);
                im += s * Math.sin(a);
                energy += (double) s * s;
            }
        }
        double purity = 2 * (re * re + im * im) / n / energy;
        assert purity > 0.95 : "tone damaged by codec: " + purity;
        double[][] volumes = {{0, 1}, {24, 1}, {36, .5}, {47, 1 / 24.0}, {48, 0}, {60, 0}}; // blocks away and volume at range 48
        for (double[] v : volumes) {
            double heard = Math.max(0, 1 - v[0] / Voice.fadeDistance(v[0], 48)); // how Simple Voice Chat fades
            assert Math.abs(heard - v[1]) < 0.001 : "volume " + heard + " at " + v[0] + " blocks";
        }
        UpdaterTest.run();
        System.out.println("OK, tone purity " + purity);
    }
}
