package com.loadbalancer;

import java.io.IOException;

public class LoadBalancerApplication {

    public static void main(String[] args) {

        try {
            LoadBalancerServer server =
                    new LoadBalancerServer();

            server.start();

        } catch (IOException e) {
        }
    }
}