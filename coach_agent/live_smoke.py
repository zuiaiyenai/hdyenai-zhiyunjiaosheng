"""Opt-in paid probe. Run with the three MOONSHOT variables in your environment."""
import asyncio
import os
from uuid import uuid4

import httpx
from openai import AsyncOpenAI
from coach import graph_for


async def main():
    base=os.environ["MOONSHOT_BASE_URL"].rstrip("/")
    if base not in {"https://api.moonshot.cn/v1","https://api.moonshot.ai/v1"}:
        raise ValueError("Use an official Moonshot endpoint")
    session=str(uuid4())
    sentence="I'm staying near the station."
    calls=[]
    async def fixture_search(args,scope):
        if str(args.session_id)!=session or scope!="synthetic": raise ValueError("Invalid fixture scope")
        if args.keyword.lower() not in {"turn:1","","station","first sentence"}: raise ValueError("Unexpected search arguments")
        calls.append(args.limit)
        return [{"messageId":"fixture-1","turnNo":1,"content":sentence}]
    async with httpx.AsyncClient(trust_env=False,follow_redirects=False) as transport, AsyncOpenAI(base_url=base,api_key=os.environ["MOONSHOT_API_KEY"],http_client=transport,max_retries=0,timeout=45) as client:
        graph=graph_for(client,os.environ["MOONSHOT_MODEL"],fixture_search)
        for prompt in [sentence,"How could I say my first sentence more naturally? Please quote it first."]:
            events=[e async for e in graph.astream(dict(session_id=session,scenario_code="travel",scope_token="synthetic",recent_messages=[],current_user_message=prompt,retrieved_messages=[],tool_results=[]),stream_mode="custom")]
            text="".join(e.get("text","") for e in events)
            if not text or events[-1]["event"]!="message_completed":raise RuntimeError("Incomplete stream")
            if calls and "station" not in text.lower():raise RuntimeError("Reply omitted fixture evidence")
            print("Live model",os.environ["MOONSHOT_MODEL"],"token chunks",len(events)-1,"tool calls",len(calls),"chars",len(text))
        if len(calls)!=1:raise RuntimeError("Expected one actual model tool call")


if __name__=="__main__":
    asyncio.run(main())
