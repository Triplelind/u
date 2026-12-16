/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

const response = await fetch("https://meteorclient.com/api/recheckMaven", {
    method: "POST",
    headers: { Authorization: process.env.SERVER_TOKEN },
    signal: AbortSignal.timeout(15_000)
});

if (!response.ok) throw new Error(`Maven index refresh failed: HTTP ${response.status}`);
