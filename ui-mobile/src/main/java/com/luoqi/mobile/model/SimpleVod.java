package com.luoqi.mobile.model;

/**
 * 历史 / 收藏列表统一使用的展示模型。
 */
public class SimpleVod {
    public String sourceKey;
    public String id;
    public String name;
    public String pic;
    public String sub;
    public Object tag;

    public SimpleVod() {
    }

    public SimpleVod(String sourceKey, String id, String name, String pic, String sub) {
        this.sourceKey = sourceKey;
        this.id = id;
        this.name = name;
        this.pic = pic;
        this.sub = sub;
    }
}
