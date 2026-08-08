package com.loadbalancer;

import java.util.List;

public class RoundRobinStrategy implements LoadBalancingStrategy {

    private int currentIndex = 0;

    @Override
    public synchronized BackendServer selectServer(
            List<BackendServer> servers) {

        if (servers.isEmpty()) {
            throw new IllegalStateException("No backend servers available");
        }

        BackendServer selectedServer =
                servers.get(currentIndex);

        currentIndex =
                (currentIndex + 1) % servers.size();

        return selectedServer;
    }
}