# Dumb pipe

This alternative is not implemented.

The phone is not the MCP server. A coding agent does not open a tool session on the handset, and the handset does not advertise MCP tools.

Device keys do not move to the phone. The phone keeps its own device credential. That credential is not an MCP access token, and the MCP access token is not copied into the phone.

OAuth stays on the relay. The existing `fsb-server` process is the resource server. This phase does not build the pipe.
