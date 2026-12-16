package meteordevelopment.meteorclient.systems.modules.misc.swarm;

public final class SwarmCommandPolicyTest {
    public static void main(String[] args) {
        for (String command : new String[] {
            "swarm follow FixturePlayer", "swarm goto 10 -20", "swarm mine minecraft:stone",
            "swarm scatter", "swarm scatter 12", "swarm stop"
        }) {
            if (!SwarmCommandPolicy.allowsRemote(command)) throw new AssertionError("Controller lost a pathing command: " + command);
        }

        for (String command : new String[] {
            "toggle esp off", "swarm toggle esp off", "swarm exec .toggle esp off", "swarm infinity-miner",
            "swarm join confirm", "swarm disconnect", "swarm connections", "swarm", "swarm ",
            "swarm  stop", "swarm stopper", "swarming stop", "swarm stop\n",
            "swarm follow " + "x".repeat(1024)
        }) {
            if (SwarmCommandPolicy.allowsRemote(command)) throw new AssertionError("Unexpected remote command was permitted: " + command);
        }
    }
}
