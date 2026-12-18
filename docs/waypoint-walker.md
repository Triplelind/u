<!-- coderabbit-ai-generated:v1 -->

# Waypoint Walker

Waypoint Walker previews and follows routes in a private single-player world. It uses the terrain currently available to the client.

## Use

1. Enable **Render → Waypoints** and open its list in a private single-player world.
2. Click **Plan** beside a waypoint in the current dimension. With **Auto Follow** disabled, the route is previewed first.
3. In **Movement → Waypoint Walker**, select **Follow Planned Route**. **Auto Follow** starts when planning finishes.
4. Press a movement key to take control. Opening a screen pauses walking. Disabling the module or leaving the world clears the route.

<!-- coderabbit-ai-generated:v1 -->

<!-- coderabbit-ai-generated-section:v1:243440f8fd70fffa4cdb8a3267a5447e12d01d8e8f04e50b354dbcc74f52541a -->

### Return point

In **Movement → Waypoint Walker**, select **Mark Return Point** while standing on walkable ground. Later, select **Plan Return**. This uses the same preview and **Auto Follow** setting as an ordinary waypoint. The point remains available after a walk ends, within the same loaded world and dimension. **Clear** removes it.

The route may end at a walkable neighbor when the waypoint itself is known to be blocked. Unloaded destination terrain cannot confirm arrival. Map Navigator waypoints can contain an estimated Y: verify the destination height before planning a walk.

<!-- /coderabbit-ai-generated:v1 -->

## Limits and safeguards

The planner searches cardinal steps through loaded, in-bounds terrain with an empty feet and head cell and a full supporting floor. It can step up or down one block when headroom is clear. It does not break or place blocks, and currently treats partial shapes such as slabs and stairs as blocked. Unknown chunks, liquids, fire, and most non-air clearance are not assumed safe. The search may stop at an unknown boundary, its work limit, or where no known route exists.

<!-- coderabbit-ai-generated:v1 -->

<!-- coderabbit-ai-generated-section:v1:c6f24a4f8882976c7b8a657aac097baaf247302e9c0e4beeaa247d9e608730ad -->

The walker checks the current edge before moving or counting the step as complete. It waits for a nearby living entity and stops after 40 consecutive blocked input ticks. A step also has an overall timeout, so a moving obstacle cannot keep resetting the timer. A completed step resets the retry budget; three repairs can be attempted without progress before the next failure stops the route. When resuming from a menu, the walker plans again from the current position. It stops if the player instance changes, it falls below the planned step, or it cannot get back to solid ground to start planning.

<!-- /coderabbit-ai-generated:v1 --> With **Stop on Damage** enabled, a decrease in health plus absorption also stops the walker. These checks do not guarantee survival: other entities, changed terrain, game physics, and mods can affect movement.

**Leg Range** limits how far a search explores from its starting position. For more distant waypoints, the walker follows a progressing partial leg and searches again. **Search Budget** caps queue entries per leg; the search examines at most 96 entries per client tick. A preview is recomputed when the player moves to a different starting block.

## Implementation

The planner uses incremental A* with a cached observation for each cell and a cached standability result for each candidate position. Search work is bounded by the configured queue budget; each expansion considers at most 12 adjacent height and direction candidates. With a binary heap and expected constant-time hash operations, a leg costs O(B log B) time and O(B) memory for budget B. Terrain observations are cached only during planning and every executed edge is rechecked against the current client world.

Live movement and rendering still require in-game verification. The automated tests cover synthetic search fixtures and watchdog behavior.
