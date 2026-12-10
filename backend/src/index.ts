export default {
  async fetch(request: Request, env: Cloudflare.Env): Promise<Response> {
    const { pathname } = new URL(request.url);

    if (request.method === "GET" && pathname === "/health") {
      // VERSION is the git commit SHA injected at deploy time; `dev` locally.
      return Response.json({ version: env.VERSION || "dev" });
    }

    return new Response("Not found", { status: 404 });
  },
} satisfies ExportedHandler<Cloudflare.Env>;
