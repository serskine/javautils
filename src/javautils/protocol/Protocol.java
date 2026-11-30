package javautils.protocol;

import javautils.Logger;

import java.util.HashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

public abstract class Protocol<Payload> implements Runnable {

    protected abstract Optional<Payload> poll();

    protected abstract void send(Payload payload);

    protected abstract boolean isDone();

    protected abstract void onReceive(Payload payload);

    @Override
    public void run() {
        while(!isDone()) {
            poll().ifPresent(payload -> onReceive(payload));
        }
    }
}
