package com.cardpricer.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;

class HistoryQueryTest {
    @TempDir Path temp;

    private static String receipt(String customer,String trader,String payment,String total,int cards,String body) {
        return "Customer Name: "+customer+"\nTrader Name: "+trader+"\nPayment Method: "+payment+"\nTotal Value: $"+total+"\nTotal Cards: "+cards+"\n"+body;
    }

    private long count(TradeHistoryService.Session session,String query) throws Exception {
        return session.page(new TradeHistoryService.Filter(query,"All",0),100,null,"").count();
    }

    @Test void wordsFieldsRangesAndExclusionsNarrowTheList() throws Exception {
        Path directory=Files.createDirectories(temp.resolve("trades"));
        Files.writeString(directory.resolve("2026-01-05_10-00-00_a.txt"),receipt("Ann Smith","Ben","Credit","250.00",12,"Black Lotus\nSol Ring"));
        Files.writeString(directory.resolve("2026-02-10_10-00-00_b.txt"),receipt("Carl Jones","Dee","Check","40.00",3,"Sol Ring\nMox Pearl"));
        var session=new TradeHistoryService.Session(directory.toString(),"");session.refresh();
        assertEquals(2,count(session,""));
        assertEquals(2,count(session,"sol ring"));
        assertEquals(1,count(session,"ring lotus"),"Words may appear in any order and any place");
        assertEquals(1,count(session,"\"mox pearl\""));
        assertEquals(0,count(session,"\"pearl mox\""),"A quoted phrase keeps its order");
        assertEquals(1,count(session,"sol ring -lotus"));
        assertEquals(1,count(session,"customer:smith"));
        assertEquals(1,count(session,"trader:dee"));
        assertEquals(0,count(session,"customer:ben"),"Team member names are not customer matches");
        assertEquals(1,count(session,"payment:check"));
        assertEquals(1,count(session,"date:2026-02"));
        assertEquals(1,count(session,"after:2026-02-01"));
        assertEquals(1,count(session,"before:2026-01-31"));
        assertEquals(1,count(session,"total>100"));
        assertEquals(1,count(session,"total<=40"));
        assertEquals(1,count(session,"cards>=10"));
        assertEquals(1,count(session,"customer:smith total>=$200 sol"));
        assertEquals(0,count(session,"customer:smith total<100"));
        assertEquals(0,count(session,"total>abc"),"A non-number is treated as text");
    }
}
