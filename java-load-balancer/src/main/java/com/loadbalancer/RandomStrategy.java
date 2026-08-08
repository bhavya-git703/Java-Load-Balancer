package com.loadbalancer;

import java.util.List;
import java.util.Random;

public class RandomStrategy implements LoadBalancingStrategy {

    private final Random random = new Random();

    @Override
    public BackendServer selectServer(
            List<BackendServer> servers) {

        if (servers.isEmpty()) {
            throw new IllegalStateException("No backend servers available");
        }

        int index = random.nextInt(servers.size());

        return servers.get(index);
    }
}