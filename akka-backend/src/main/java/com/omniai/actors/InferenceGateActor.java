package com.omniai.actors;

import akka.actor.typed.ActorRef;
import akka.actor.typed.Behavior;
import akka.actor.typed.javadsl.AbstractBehavior;
import akka.actor.typed.javadsl.ActorContext;
import akka.actor.typed.javadsl.Behaviors;
import akka.actor.typed.javadsl.Receive;
import akka.actor.typed.javadsl.TimerScheduler;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Cluster-singleton gate in front of the single Ollama instance.
 *
 * Every component that wants to run inference (chat, benchmarks, data
 * insights) must first acquire a lease here and release it afterwards.
 *
 *  - Shared leases: up to {@code permits} run at the same time (chat).
 *  - Exclusive leases: wait until nothing else runs and block everything
 *    else while held (benchmark runs, so their timings are not skewed by
 *    concurrent chat traffic).
 *  - Strict FIFO: a waiting exclusive request is not overtaken by later
 *    shared ones, so benchmarks cannot be starved.
 *  - Bounded queue: requests beyond {@code max-queue} are rejected at once;
 *    requests waiting longer than {@code max-queue-wait} are expired.
 *  - Lease timeout: a lease held longer than {@code lease-timeout} is
 *    reclaimed, so a lost Release cannot block the system forever.
 */
public class InferenceGateActor
    extends AbstractBehavior<InferenceGateActor.Command> {

    public interface Command {}

    public interface Response {
        String leaseId();
    }

    public record Acquire(
        String leaseId,
        String kind,
        boolean exclusive,
        ActorRef<Response> replyTo
    ) implements Command {}

    public record Release(String leaseId) implements Command {}

    public record GetStatus(ActorRef<Status> replyTo) implements Command {}

    public record Granted(String leaseId) implements Response {}

    public record Rejected(String leaseId, String reason) implements Response {}

    public record LeaseInfo(
        String leaseId,
        String kind,
        boolean exclusive,
        long ageMs
    ) {}

    public record Status(
        int permits,
        int inUse,
        boolean exclusiveHeld,
        int queued,
        int maxQueue,
        List<LeaseInfo> active,
        List<LeaseInfo> waiting,
        long totalGranted,
        long totalRejected,
        long totalExpired,
        long totalReclaimed
    ) {}

    private enum Tick implements Command { INSTANCE }

    private record Lease(
        String leaseId,
        String kind,
        boolean exclusive,
        ActorRef<Response> replyTo,
        long sinceNanos
    ) {}

    private final int permits;
    private final int maxQueue;
    private final Duration maxQueueWait;
    private final Duration leaseTimeout;

    private final Map<String, Lease> active = new LinkedHashMap<>();
    private final Deque<Lease> waiting = new ArrayDeque<>();

    private long totalGranted;
    private long totalRejected;
    private long totalExpired;
    private long totalReclaimed;

    public static Behavior<Command> create() {
        return Behaviors.setup(context ->
            Behaviors.withTimers(timers ->
                new InferenceGateActor(context, timers)
            )
        );
    }

    private InferenceGateActor(
        ActorContext<Command> context,
        TimerScheduler<Command> timers
    ) {
        super(context);
        var config = context.getSystem().settings().config()
            .getConfig("omniai.gate");
        this.permits = config.getInt("permits");
        this.maxQueue = config.getInt("max-queue");
        this.maxQueueWait = config.getDuration("max-queue-wait");
        this.leaseTimeout = config.getDuration("lease-timeout");

        timers.startTimerWithFixedDelay(
            Tick.INSTANCE, Duration.ofSeconds(1)
        );

        context.getLog().info(
            "Inference gate started: {} permits, queue {}", permits, maxQueue
        );
    }

    @Override
    public Receive<Command> createReceive() {
        return newReceiveBuilder()
            .onMessage(Acquire.class, this::onAcquire)
            .onMessage(Release.class, this::onRelease)
            .onMessage(GetStatus.class, this::onGetStatus)
            .onMessageEquals(Tick.INSTANCE, this::onTick)
            .build();
    }

    private Behavior<Command> onAcquire(Acquire message) {

        if (active.containsKey(message.leaseId())
            || waiting.stream().anyMatch(l -> l.leaseId().equals(message.leaseId()))) {
            // Duplicate request: ignore, the first one will be answered
            return this;
        }

        if (waiting.size() >= maxQueue) {
            totalRejected++;
            message.replyTo().tell(new Rejected(
                message.leaseId(), "Inference queue is full"
            ));
            return this;
        }

        waiting.addLast(new Lease(
            message.leaseId(), message.kind(), message.exclusive(),
            message.replyTo(), System.nanoTime()
        ));
        grantWhatFits();
        return this;
    }

    private Behavior<Command> onRelease(Release message) {
        if (active.remove(message.leaseId()) == null) {
            // Cancel a request that is still waiting
            waiting.removeIf(l -> l.leaseId().equals(message.leaseId()));
        }
        grantWhatFits();
        return this;
    }

    private Behavior<Command> onTick() {
        long now = System.nanoTime();

        Iterator<Lease> queued = waiting.iterator();
        while (queued.hasNext()) {
            Lease lease = queued.next();
            if (now - lease.sinceNanos() > maxQueueWait.toNanos()) {
                queued.remove();
                totalExpired++;
                lease.replyTo().tell(new Rejected(
                    lease.leaseId(), "Waited too long for an inference slot"
                ));
            }
        }

        Iterator<Lease> held = active.values().iterator();
        while (held.hasNext()) {
            Lease lease = held.next();
            if (now - lease.sinceNanos() > leaseTimeout.toNanos()) {
                held.remove();
                totalReclaimed++;
                getContext().getLog().warn(
                    "Reclaimed {} lease {} after {}",
                    lease.kind(), lease.leaseId(), leaseTimeout
                );
            }
        }

        grantWhatFits();
        return this;
    }

    private Behavior<Command> onGetStatus(GetStatus message) {
        long now = System.nanoTime();
        List<LeaseInfo> activeInfo = new ArrayList<>();
        for (Lease l : active.values()) activeInfo.add(info(l, now));
        List<LeaseInfo> waitingInfo = new ArrayList<>();
        for (Lease l : waiting) waitingInfo.add(info(l, now));

        message.replyTo().tell(new Status(
            permits, active.size(), exclusiveHeld(), waiting.size(), maxQueue,
            activeInfo, waitingInfo,
            totalGranted, totalRejected, totalExpired, totalReclaimed
        ));
        return this;
    }

    // Grant from the head of the queue while the head fits (strict FIFO)
    private void grantWhatFits() {
        while (!waiting.isEmpty()) {
            Lease head = waiting.peekFirst();
            boolean fits = head.exclusive()
                ? active.isEmpty()
                : !exclusiveHeld() && active.size() < permits;
            if (!fits) {
                return;
            }
            waiting.pollFirst();
            Lease granted = new Lease(
                head.leaseId(), head.kind(), head.exclusive(),
                head.replyTo(), System.nanoTime()
            );
            active.put(granted.leaseId(), granted);
            totalGranted++;
            granted.replyTo().tell(new Granted(granted.leaseId()));
        }
    }

    private boolean exclusiveHeld() {
        return active.values().stream().anyMatch(Lease::exclusive);
    }

    private static LeaseInfo info(Lease lease, long now) {
        return new LeaseInfo(
            lease.leaseId(), lease.kind(), lease.exclusive(),
            (now - lease.sinceNanos()) / 1_000_000
        );
    }
}
