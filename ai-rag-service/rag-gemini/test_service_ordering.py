#!/usr/bin/env python3
"""
Test để kiểm tra thứ tự services được trả về
"""

import requests
import json

BACKEND_URL = "http://localhost:8000"

def test_service_ordering(query):
    print(f"\n{'='*80}")
    print(f"🧪 Query: {query}")
    print(f"{'='*80}")
    
    response = requests.post(
        f"{BACKEND_URL}/api/chat",
        json={
            "message": query,
            "conversation_history": [],
            "user_id": 1
        },
        timeout=30
    )
    
    if response.status_code == 200:
        data = response.json()
        services = data.get('recommended_services', [])
        
        print(f"\n📊 Recommended Services ({len(services)}):")
        
        if services:
            for i, svc in enumerate(services, 1):
                print(f"\n   {i}. {svc['service_name']}")
                print(f"      Type: {svc['service_type']}")
                print(f"      Confidence: {svc['confidence']}")
                print(f"      ID: {svc.get('service_id')}")
                print(f"      Price: {svc.get('price', 'N/A'):,} VNĐ" if svc.get('price') else "      Price: N/A")
                
                # Highlight if this is position #1
                if i == 1:
                    print(f"      ⭐ ĐỨ ĐẦU - Khớp chính xác nhất!")
        else:
            print("   ⚠️  No services found")
            
        # Verify order is correct
        print(f"\n✅ Validation:")
        if services and len(services) > 0:
            first_service = services[0]['service_name'].lower()
            
            # Check if query keywords are in first service
            query_lower = query.lower()
            query_keywords = [w for w in query_lower.split() if len(w) > 3]
            
            matches_in_first = sum(1 for kw in query_keywords if kw in first_service)
            
            print(f"   Query keywords: {query_keywords}")
            print(f"   First service: {services[0]['service_name']}")
            print(f"   Keyword matches: {matches_in_first}/{len(query_keywords)}")
            
            if matches_in_first >= 2:
                print(f"   ✅ PASS - Dịch vụ khớp nhất đứng đầu!")
            else:
                print(f"   ⚠️  WARNING - Dịch vụ đầu tiên có vẻ không khớp tốt nhất")
    else:
        print(f"❌ Error: {response.status_code}")

def main():
    print("\n" + "="*80)
    print("🧪 TEST: Service Ordering (Thứ tự ưu tiên)")
    print("="*80)
    
    test_cases = [
        "Đặt gói khám tiền hôn nhân",
        "Tôi muốn khám sức khỏe tiền sản",
        "Gói khám cho doanh nghiệp",
        "Khám sức khỏe tổng quát",
        "Xét nghiệm máu",
    ]
    
    for query in test_cases:
        test_service_ordering(query)
        print("\n" + "-"*80)

if __name__ == "__main__":
    main()
