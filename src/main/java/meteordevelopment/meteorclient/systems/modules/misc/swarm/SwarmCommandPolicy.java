package meteordevelopment.meteorclient.systems.modules.misc.swarm;

/** The Swarm wire protocol may issue pathing commands, but has no local command authority. */
final class SwarmCommandPolicy {
    private SwarmCommandPolicy() {}

    static boolean allowsRemote(String command) {
        if (command.length() > 1024 || !command.startsWith("swarm ")) return false;
        for (int i = 6; i < command.length(); i++) {
            if (Character.isISOControl(command.charAt(i))) return false;
        }

        int end = command.indexOf(' ', 6);
        return switch (command.substring(6, end == -1 ? command.length() : end)) {
            case "follow", "goto", "mine", "scatter", "stop" -> true;
            default -> false;
        };
    }
}
