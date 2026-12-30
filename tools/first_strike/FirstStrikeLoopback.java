package mindustry.net;

import java.io.IOException;
import java.net.InetSocketAddress;

/** Use the shipped transport and packet handlers. Bind both sockets to this computer only. */
public final class FirstStrikeLoopback extends ArcNetProvider {
    @Override public void hostServer(int port)throws IOException{
        var address=new InetSocketAddress("127.0.0.1",port);
        connections.clear();
        server.bind(address,address);
        serverThread=new Thread(server::run,"First Strike · local integration test");
        serverThread.setDaemon(true);
        serverThread.start();
    }
}
