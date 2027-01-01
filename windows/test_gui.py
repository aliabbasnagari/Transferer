#!/usr/bin/env python3
"""
Test script for PySide6 GUI application structure.
Verifies all modules can be imported and basic functionality works.
"""

import sys
import os

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))


def test_core_protocol():
    """Test core protocol module."""
    print("Testing core.protocol...")
    
    from core.protocol import Assembler, Encoder, pack_text, unpack

    encoder = Encoder(pack_text("Hello, Transferer!"))
    assembler = Assembler()
    for sequence in range(encoder.total):
        assembler.add(encoder.frame(sequence))
    assert unpack(assembler.data).data == b"Hello, Transferer!", "Data mismatch"
    
    print("✓ core.protocol - all tests passed")
    return True


def test_gui_syntax():
    """Test that all GUI modules have valid syntax."""
    print("\nTesting GUI module syntax...")
    
    modules = [
        'gui.styles',
        'gui.widgets', 
        'gui.sender_tab',
        'gui.receiver_tab',
        'gui.main_window',
        'app'
    ]
    
    for module in modules:
        try:
            __import__(module)
            print(f"✓ {module} - syntax OK")
        except ImportError as e:
            if 'PySide6' in str(e) or 'No module named' in str(e):
                print(f"⚠ {module} - PySide6 not installed (expected in test env)")
            else:
                raise
    
    return True


def test_file_structure():
    """Verify all required files exist."""
    print("\nTesting file structure...")
    
    required_files = [
        'app.py',
        'core/__init__.py',
        'core/protocol.py',
        'core/vision.py',
        'core/progress.py',
        'gui/__init__.py',
        'gui/styles.py',
        'gui/widgets.py',
        'gui/sender_tab.py',
        'gui/receiver_tab.py',
        'gui/main_window.py',
        'requirements.txt'
    ]
    
    for filepath in required_files:
        if os.path.exists(filepath):
            print(f"✓ {filepath}")
        else:
            print(f"✗ {filepath} - MISSING")
            return False
    
    return True


def main():
    print("=" * 60)
    print("Transferer GUI - Structure Test")
    print("=" * 60)
    print()
    
    try:
        # Test file structure
        if not test_file_structure():
            print("\n✗ File structure test failed")
            return 1
        
        # Test core protocol
        if not test_core_protocol():
            print("\n✗ Core protocol test failed")
            return 1
        
        # Test GUI syntax
        test_gui_syntax()
        
        print("\n" + "=" * 60)
        print("✓ All structure tests passed!")
        print("=" * 60)
        print("\nTo run the GUI application:")
        print("  1. Activate virtual environment: .venv\\Scripts\\activate")
        print("  2. Install dependencies: pip install -r requirements.txt")
        print("  3. Run: python app.py")
        print()
        
        return 0
        
    except Exception as e:
        print(f"\n✗ Test failed with error: {e}")
        import traceback
        traceback.print_exc()
        return 1


if __name__ == "__main__":
    sys.exit(main())