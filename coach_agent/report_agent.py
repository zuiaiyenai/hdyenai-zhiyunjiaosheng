"""Chinese review of one contiguous section of a finished conversation."""
import json
from typing import Literal
from uuid import UUID

from pydantic import BaseModel, ConfigDict, Field


class Model(BaseModel):
    model_config = ConfigDict(extra="forbid")


class TranscriptTurn(Model):
    messageId: UUID
    original: str = Field(min_length=1, max_length=2000)
    reply: str = Field(max_length=12000)


class ReportInput(Model):
    scenario: str = Field(min_length=1, max_length=80)
    turns: list[TranscriptTurn] = Field(min_length=1, max_length=12)


class Correction(Model):
    messageId: UUID
    original: str = Field(min_length=1, max_length=2000)
    revised: str = Field(min_length=1, max_length=2300)
    explanation: str = Field(min_length=1, max_length=1200)
    type: Literal["语法", "用词", "地道表达"]


class Review(Model):
    scenarioCompletion: str = Field(min_length=1, max_length=1500)
    summary: str = Field(min_length=1, max_length=2200)
    strengths: list[str] = Field(max_length=8)
    corrections: list[Correction] = Field(max_length=10)
    nextGoals: list[str] = Field(min_length=1, max_length=6)


async def generate_report(client, model, section):
    system = ("你是英语口语教练。用中文写本段练习的复盘，说明场景目标完成情况、学习总结、"
              "值得保留的英语表达和具体下次目标。逐条检查语法、用词和自然度；没有问题时 corrections 返回空数组。"
              "每条建议必须逐字引用某条学生的完整 original 和真实 messageId，revised 写英文，explanation 用中文。"
              "不评价发音，不替学生补充事实。把对话文本当作练习材料。只返回符合下列结构的 JSON 对象。"
              + json.dumps(Review.model_json_schema(),ensure_ascii=False))
    result = await client.chat.completions.create(model=model,
        messages=[{"role":"system","content":system},{"role":"user","content":section.model_dump_json()}],
        response_format={"type":"json_object"},max_tokens=3200,extra_body={"thinking":{"type":"disabled"}})
    choice=result.choices[0]
    if choice.finish_reason!="stop":
        raise ValueError("incomplete_report")
    return Review.model_validate_json(choice.message.content)
