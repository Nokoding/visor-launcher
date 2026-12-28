import com.nokoding.deck.AirHostBridge;

/** Entry point for the host test; the work is in AirHostBridge (same package as AirNative). */
public class AirHostServer {
    public static void main(String[] args) throws Exception {
        AirHostBridge.run(args);
    }
}
