<!-- coderabbit-ai-generated:v1 -->

# Compare multiplayer soak traces

Run this after a controlled server test with one directory per server and three files in each:

- `server.log`: the server log, including numbered messages such as `[Server] Local fixture checkpoint 1`.
- `client.log`: the client log showing which numbered messages reached the render thread.
- `samples.csv`: one row at the start and after each workload round. Use the columns `connected_seconds,client_rss_mib,client_heap_used_mib,client_full_gc,server_rss_mib`.

Use a fresh log and sample file for each case. Send one numbered checkpoint after every sample except the final sample. Test only servers you administer or have permission to use.

From the repository root:

```sh
python3 tools/compat-soak/compare.py /path/to/fixture vanilla:180 lithium:420
```

The command exits with the first missing, duplicate, or out-of-order checkpoint, or if a run ended before its required duration. If both traces agree, it reports observed duration, counts, sampled memory, and errors logged after the first client checkpoint.

Stable process memory in a short run cannot rule out a slow leak. The workload and screenshots are also needed to assess gameplay and rendering.
